package me.jagajaga.persist.ui.list

import me.jagajaga.persist.data.SessionInfo

enum class ChatGrouping { Recent, Projects }

/** How the chat list is ordered; kept apart from the composables so it can be tested. */
object ChatOrder {
    /** The chats whose title or folder holds every word typed; all of them when nothing is. */
    fun matching(sessions: List<SessionInfo>, query: String): List<SessionInfo> {
        val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return if (words.isEmpty()) sessions else sessions.filter { s -> words.all { s.title.contains(it, ignoreCase = true) || s.cwd.contains(it, ignoreCase = true) } }
    }

    /** Newest activity first, across every project. */
    fun recent(sessions: List<SessionInfo>): List<SessionInfo> =
        sessions.sortedByDescending { it.lastActivityAt }

    /** By project, the project with the newest chat first, and newest first within each. */
    fun byProject(sessions: List<SessionInfo>): List<Pair<String, List<SessionInfo>>> =
        sessions.groupBy { it.folder }
            .map { (folder, list) -> folder to recent(list) }
            .sortedByDescending { (_, list) -> list.first().lastActivityAt }

    /** The chats doing something right now, for switching between them. */
    fun active(sessions: List<SessionInfo>): List<SessionInfo> = recent(sessions.filter { it.working })

    /**
     * The chats above a chat, and the order a swipe walks them: everything
     * working first, then the most recent, [current] always among them.
     */
    fun strip(sessions: List<SessionInfo>, current: String, max: Int = 15): List<SessionInfo> {
        val working = active(sessions)
        val rest = recent(sessions).filter { !it.working }
        val list = (working + rest).take(max)
        if (list.any { it.id == current }) return list
        val mine = sessions.firstOrNull { it.id == current } ?: return list
        return list.take(max - 1) + mine
    }
}
