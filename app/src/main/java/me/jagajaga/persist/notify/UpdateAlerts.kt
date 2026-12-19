package me.jagajaga.persist.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import me.jagajaga.persist.MainActivity
import me.jagajaga.persist.R
import me.jagajaga.persist.container
import me.jagajaga.persist.net.ConnectionState
import me.jagajaga.persist.ui.viewer.UpdateCheck

internal object UpdateAlerts {
    const val ACTION = "me.jagajaga.persist.UPDATE"
    private const val CHANNEL = "updates"
    private const val HOUR = 3_600_000L
    val pending = MutableStateFlow<String?>(null)

    fun open(context: Context) {
        val version = context.getSharedPreferences("updates", Context.MODE_PRIVATE).getString("shown", null) ?: return
        val installed = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: return
        if (UpdateCheck.isNewer(version, installed)) pending.value = version
    }

    fun watch(context: Context) {
        val c = context.container
        val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
        val installed = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: return
        c.scope.launch {
            c.gateway.state.collectLatest { state ->
                if (state !is ConnectionState.Online) return@collectLatest
                while (true) {
                    val remaining = prefs.getLong("next", 0) - System.currentTimeMillis()
                    if (remaining in 1L..6 * HOUR) delay(remaining)
                    // Back off across reconnects even when the server is unavailable.
                    prefs.edit().putLong("next", System.currentTimeMillis() + HOUR).apply()
                    val release = runCatching { c.store.appRelease(download = false) }.getOrNull() ?: continue
                    prefs.edit().putLong("next", System.currentTimeMillis() + 6 * HOUR).apply()
                    val version = release.version
                    if (!UpdateCheck.shouldNotify(version, installed, prefs.getString("shown", null))) continue
                    prefs.edit().putString("shown", version).apply()
                    if (!post(context, version)) pending.value = version
                }
            }
        }
    }

    private fun post(context: Context, version: String): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return false
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT))
        val intent = Intent(context, MainActivity::class.java).setAction(ACTION)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val tap = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val alert = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Claude Persist $version is available")
            .setContentText("Tap to review and install the update.")
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        return try {
            manager.notify(CHANNEL, 1, alert)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
