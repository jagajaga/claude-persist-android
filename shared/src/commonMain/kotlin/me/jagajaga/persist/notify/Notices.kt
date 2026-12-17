package me.jagajaga.persist.notify

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.jagajaga.persist.Container

/** The system's notifications: one per chat and kind, replaced rather than piled up. */
interface NoticeDisplay {
    /** Whether the system lets the app notify at all. */
    val enabled: Boolean

    /** Show [notice] as notification [id]; a tap opens [sessionId], on its task board when [tasks]. */
    fun show(id: Int, sessionId: String, notice: NotifyRules.Notice, tasks: Boolean)

    fun cancel(id: Int)
}

/**
 * What is worth a notification and when it comes down again, the same on
 * every platform: from the background connection, from Google, or from a
 * desktop app that simply stays connected.
 */
object Notices {
    private val pending = PendingRequests()

    fun idFor(sessionId: String, channel: String) = (sessionId + channel).hashCode()

    /** A chat was opened: whatever it notified about has been seen. */
    fun clearChat(c: Container, sessionId: String) {
        pending.forget(sessionId)
        c.platform.notices.cancel(idFor(sessionId, NotifyRules.ATTENTION))
        c.platform.notices.cancel(idFor(sessionId, NotifyRules.DONE))
    }

    /** Its task board was opened: its decisions have been seen, but not what waits in the chat itself. */
    fun boardSeen(c: Container, sessionId: String) {
        if (pending.boardSeen(sessionId)) c.platform.notices.cancel(idFor(sessionId, NotifyRules.ATTENTION))
    }

    /** A chat's replies were read on its board. */
    fun repliesSeen(c: Container, sessionId: String) {
        c.platform.notices.cancel(idFor(sessionId, NotifyRules.DONE))
    }

    /** Post it, unless you are looking at that very chat right now. */
    fun maybePost(c: Container, sessionId: String, event: JsonObject) {
        // Track what is waiting, so an answer -- here, in the editor, anywhere --
        // takes the "needs you" notification down once nothing in the chat waits.
        val inner = event["event"] as? JsonObject
        val type = (inner?.get("type") as? JsonPrimitive)?.content
        val requestId = (inner?.get("requestId") as? JsonPrimitive)?.content
        if (requestId != null && (type == "permission_request" || type == "question_request")) pending.asked(sessionId, requestId)
        if (requestId != null && type == "permission_resolved") {
            answered(c, sessionId, requestId)
            return
        }
        val session = c.store.sessions.value.firstOrNull { it.id == sessionId }
        val notice = NotifyRules.notice(session?.title ?: "", event, session?.engine) ?: return
        post(c, sessionId, notice)
    }

    /** A request was answered, anywhere: down with "needs you" once nothing in the chat waits. */
    fun answered(c: Container, sessionId: String, requestId: String?) {
        if (requestId == null || pending.answered(sessionId, requestId)) c.platform.notices.cancel(idFor(sessionId, NotifyRules.ATTENTION))
    }

    /**
     * Show it -- from the background connection or from Google alike --
     * unless you are looking at that very chat, or switched that kind off.
     */
    fun post(c: Container, sessionId: String, notice: NotifyRules.Notice, requestId: String? = null) {
        if (requestId != null && notice.channel == NotifyRules.ATTENTION) pending.asked(sessionId, requestId)
        val fromBoard = PendingRequests.isBoard(requestId)
        // The board shows its decisions and the replies. A request in the chat is not on the board, so there it still notifies.
        val onBoard = fromBoard || notice.channel == NotifyRules.DONE
        if (AppVisibility.visible && (c.store.isOpen(sessionId) || (onBoard && c.store.boards.isShown(sessionId)))) return
        // Each kind has its own switch in Settings.
        val wanted = if (notice.channel == NotifyRules.ATTENTION) c.settings.notifyNeedsMe else c.settings.notifyDone
        if (!wanted) return
        if (!c.platform.notices.enabled) return
        runCatching { c.platform.notices.show(idFor(sessionId, notice.channel), sessionId, notice, tasks = fromBoard) }
    }
}

/** Whether the app is on screen; set by the activity, or by the desktop window. */
object AppVisibility {
    @Volatile
    var visible = false
}
