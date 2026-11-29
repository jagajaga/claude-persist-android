package me.jagajaga.persist.data

/** Which chats are on screen, counting the screens each is on. */
class OpenChats {
    private val screens = HashMap<String, Int>()

    @Synchronized
    fun opened(id: String) {
        screens[id] = (screens[id] ?: 0) + 1
    }

    /** True when that was its last screen. */
    @Synchronized
    fun closed(id: String): Boolean {
        val left = (screens[id] ?: return false) - 1
        if (left > 0) screens[id] = left else screens -= id
        return left <= 0
    }

    @Synchronized
    operator fun contains(id: String): Boolean = id in screens

    @Synchronized
    fun ids(): List<String> = screens.keys.toList()
}
