package me.jagajaga.persist.ui.list

/**
 * The chats you have open, like editor tabs: opened by you, closed by you,
 * in the order you opened them. What the strip shows and a swipe walks.
 */
object Tabs {
    /** Opening one already open just goes to it; a new one goes on the end. */
    fun open(tabs: List<String>, id: String): List<String> = if (id in tabs) tabs else tabs + id

    /**
     * Close [id]. Returns the tabs left and the one to show: closing the tab
     * in view moves to its right-hand neighbour, or the left one at the end,
     * or none when it was the last.
     */
    fun close(tabs: List<String>, id: String, current: String): Pair<List<String>, String?> {
        val at = tabs.indexOf(id)
        if (at < 0) return tabs to current
        val left = tabs - id
        if (id != current) return left to current
        return left to (left.getOrNull(at) ?: left.lastOrNull())
    }

    /**
     * The tabs to show. The chat this screen was opened on is added once --
     * until that is saved, it is shown as if it were. After that it is a tab
     * like any other: adding it on every redraw put it straight back the
     * moment you closed it.
     */
    fun visible(saved: List<String>, startId: String, startSaved: Boolean, known: Set<String>): List<String> =
        existing(if (startSaved) saved else open(saved, startId), known)

    /** Chats deleted elsewhere drop out. */
    fun existing(tabs: List<String>, known: Set<String>): List<String> =
        if (known.isEmpty()) tabs else tabs.filter { it in known }

    /** [id] moved to place [to], as a dragged tab lands. */
    fun move(tabs: List<String>, id: String, to: Int): List<String> {
        if (id !in tabs) return tabs
        val rest = tabs - id
        return rest.toMutableList().apply { add(to.coerceIn(0, rest.size), id) }
    }

    /** Cmd+1 to Cmd+8 pick that tab, Cmd+9 the last, however many there are -- as in a browser. */
    fun pick(tabs: List<String>, n: Int): String? = if (n == 9) tabs.lastOrNull() else tabs.getOrNull(n - 1)

    /** A closed tab back where it was, or on the end if the strip is shorter now. */
    fun reopen(tabs: List<String>, id: String, at: Int): List<String> =
        if (id in tabs) tabs else tabs.toMutableList().apply { add(at.coerceIn(0, size), id) }

    /**
     * How wide each tab is, as in Firefox: all the same, sharing the room
     * there is, never wider than [max]; below [min] they stop shrinking and
     * the strip scrolls instead. [gap] is the space between two tabs.
     */
    fun width(room: Float, count: Int, min: Float, max: Float, gap: Float): Float {
        if (count <= 0) return max
        val share = (room - gap * (count - 1)) / count
        return share.coerceIn(min, max)
    }
}
