package me.jagajaga.persist.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import me.jagajaga.persist.MainActivity
import me.jagajaga.persist.R
import me.jagajaga.persist.container

/**
 * Keeps the connection while the app is in the background and turns what
 * matters -- Claude waiting on you, a turn finished -- into notifications.
 *
 * Off unless switched on in Settings: it holds a connection open, and the
 * system shows a small persistent notification for that, which is the honest
 * price of hearing about a permission request within seconds.
 */
class NotifyService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Notifications.channels(this)
        val ongoing = NotificationCompat.Builder(this, Notifications.CONNECTION)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Following your chats")
            .setContentText("You'll hear when a chat needs you or finishes")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(Notifications.openApp(this, null))
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(Notifications.ONGOING_ID, ongoing, ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING)
        } else {
            startForeground(Notifications.ONGOING_ID, ongoing)
        }
        running = true
        val c = container
        c.store.wantFeed(true)
        c.startGateway()
        scope.launch {
            c.store.incoming.collect { (sessionId, event) -> Notifications.maybePost(this@NotifyService, sessionId, event) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        running = false
        container.store.wantFeed(false)
        // Google brings notifications now, or they were switched off: no reason to stay connected off screen.
        container.pauseIfIdle()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        @Volatile
        var running = false

        fun start(context: Context) {
            context.startForegroundService(Intent(context, NotifyService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, NotifyService::class.java))
        }
    }
}

object Notifications {
    const val CONNECTION = "connection"
    const val ONGOING_ID = 1
    const val EXTRA_CHAT = "openChat"
    /** Open the chat's task board rather than the chat. */
    const val EXTRA_TASKS = "openTasks"

    fun channels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(NotifyRules.ATTENTION, "A chat needs you", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Permission requests and questions"
        })
        nm.createNotificationChannel(NotificationChannel(NotifyRules.DONE, "Turn finished", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "A chat finished what it was doing"
        })
        nm.createNotificationChannel(NotificationChannel(CONNECTION, "Background connection", NotificationManager.IMPORTANCE_MIN).apply {
            description = "Shown while the app follows your chats in the background"
        })
    }

    fun openApp(context: Context, sessionId: String?, tasks: Boolean = false): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .apply { sessionId?.let { putExtra(EXTRA_CHAT, it).putExtra(EXTRA_TASKS, tasks) } }
        return PendingIntent.getActivity(
            context,
            // Intents differing only in their extras are one intent to Android: the two must not share a code.
            sessionId?.let { (it + if (tasks) "/tasks" else "").hashCode() } ?: 0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private val pending = PendingRequests()

    private fun idFor(sessionId: String, channel: String) = (sessionId + channel).hashCode()

    /** A chat was opened: whatever it notified about has been seen. */
    fun clearChat(context: Context, sessionId: String) {
        pending.forget(sessionId)
        val nm = NotificationManagerCompat.from(context)
        nm.cancel(idFor(sessionId, NotifyRules.ATTENTION))
        nm.cancel(idFor(sessionId, NotifyRules.DONE))
    }

    /** Its task board was opened: its decisions have been seen, but not what waits in the chat itself. */
    fun boardSeen(context: Context, sessionId: String) {
        if (pending.boardSeen(sessionId)) NotificationManagerCompat.from(context).cancel(idFor(sessionId, NotifyRules.ATTENTION))
    }

    /** A chat's replies were read on its board. */
    fun repliesSeen(context: Context, sessionId: String) {
        NotificationManagerCompat.from(context).cancel(idFor(sessionId, NotifyRules.DONE))
    }

    /** Post it, unless you are looking at that very chat right now. */
    fun maybePost(context: Context, sessionId: String, event: kotlinx.serialization.json.JsonObject) {
        val c = context.container
        // Track what is waiting, so an answer -- here, in the editor, anywhere --
        // takes the "needs you" notification down once nothing in the chat waits.
        val inner = event["event"] as? kotlinx.serialization.json.JsonObject
        val type = (inner?.get("type") as? kotlinx.serialization.json.JsonPrimitive)?.content
        val requestId = (inner?.get("requestId") as? kotlinx.serialization.json.JsonPrimitive)?.content
        if (requestId != null && (type == "permission_request" || type == "question_request")) pending.asked(sessionId, requestId)
        if (requestId != null && type == "permission_resolved") {
            answered(context, sessionId, requestId)
            return
        }
        val session = c.store.sessions.value.firstOrNull { it.id == sessionId }
        val notice = NotifyRules.notice(session?.title ?: "", event, session?.engine) ?: return
        post(context, sessionId, notice)
    }

    /** A request was answered, anywhere: down with "needs you" once nothing in the chat waits. */
    fun answered(context: Context, sessionId: String, requestId: String?) {
        if (requestId == null || pending.answered(sessionId, requestId)) NotificationManagerCompat.from(context).cancel(idFor(sessionId, NotifyRules.ATTENTION))
    }

    /**
     * Run the background connection only when it is the way notifications
     * arrive: switched on, and the server not sending them through Google.
     */
    fun follow(context: Context) {
        val s = context.container.settings
        if (s.notify && !s.pushActive) NotifyService.start(context) else NotifyService.stop(context)
    }

    /**
     * Show it -- from the background connection or from Google alike --
     * unless you are looking at that very chat, or switched that kind off.
     */
    fun post(context: Context, sessionId: String, notice: NotifyRules.Notice, requestId: String? = null) {
        val c = context.container
        if (requestId != null && notice.channel == NotifyRules.ATTENTION) pending.asked(sessionId, requestId)
        val fromBoard = PendingRequests.isBoard(requestId)
        // The board shows its decisions and the replies. A request in the chat is not on the board, so there it still notifies.
        val onBoard = fromBoard || notice.channel == NotifyRules.DONE
        if (AppVisibility.visible && (c.store.isOpen(sessionId) || (onBoard && c.store.boards.isShown(sessionId)))) return
        // Each kind has its own switch in Settings.
        val wanted = if (notice.channel == NotifyRules.ATTENTION) c.settings.notifyNeedsMe else c.settings.notifyDone
        if (!wanted) return
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        channels(context)
        val n: Notification = NotificationCompat.Builder(context, notice.channel)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(notice.title)
            .setContentText(notice.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notice.text))
            .setAutoCancel(true)
            .setPriority(if (notice.channel == NotifyRules.ATTENTION) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(if (notice.channel == NotifyRules.ATTENTION) NotificationCompat.CATEGORY_MESSAGE else NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openApp(context, sessionId, tasks = fromBoard))
            .build()
        // One per chat and kind: a newer one replaces the last rather than piling up.
        val id = idFor(sessionId, notice.channel)
        runCatching { NotificationManagerCompat.from(context).notify(id, n) }
    }
}

/** Whether the app is on screen; set by the activity. */
object AppVisibility {
    @Volatile
    var visible = false
}
