package me.jagajaga.persist.notify

/**
 * Which permission requests and questions are still waiting, per chat: a
 * chat's "needs you" notification stays up exactly while one does.
 */
class PendingRequests {
    companion object {
        /** A decision on the task board, not a request in the chat. */
        fun isBoard(requestId: String?): Boolean = requestId?.startsWith("board:") == true
    }

    private val waiting = HashMap<String, MutableSet<String>>()

    @Synchronized
    fun asked(sessionId: String, requestId: String) {
        waiting.getOrPut(sessionId) { mutableSetOf() } += requestId
    }

    /** True when this answer leaves the chat with nothing waiting: time to take its notification down. */
    @Synchronized
    fun answered(sessionId: String, requestId: String): Boolean {
        val set = waiting[sessionId] ?: return true
        set -= requestId
        if (set.isEmpty()) waiting -= sessionId
        return set.isEmpty()
    }

    /** The board was opened, so its decisions have been seen. True when that leaves nothing waiting in the chat. */
    @Synchronized
    fun boardSeen(sessionId: String): Boolean {
        val set = waiting[sessionId] ?: return false
        if (!set.removeAll { isBoard(it) }) return false
        if (set.isEmpty()) waiting -= sessionId
        return set.isEmpty()
    }

    @Synchronized
    fun forget(sessionId: String) {
        waiting -= sessionId
    }
}
