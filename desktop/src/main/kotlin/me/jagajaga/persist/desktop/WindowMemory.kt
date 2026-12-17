package me.jagajaga.persist.desktop

import me.jagajaga.persist.Prefs
import java.awt.Rectangle

/**
 * The window opens where it was closed, at the size it had: kept in the
 * settings. A place no longer on any screen (a monitor unplugged) is
 * forgotten, and the window opens centred instead.
 */
class WindowMemory(private val prefs: Prefs) {
    data class Bounds(val x: Int?, val y: Int?, val width: Int, val height: Int, val maximized: Boolean)

    fun load(screens: List<Rectangle>): Bounds {
        val w = prefs.getInt(W, DEFAULT_WIDTH).coerceAtLeast(MIN_WIDTH)
        val h = prefs.getInt(H, DEFAULT_HEIGHT).coerceAtLeast(MIN_HEIGHT)
        val x = prefs.getInt(X, Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE }
        val y = prefs.getInt(Y, Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE }
        // Enough of its title bar on some screen to grab it by.
        val visible = x != null && y != null && screens.any { it.intersects(Rectangle(x, y, w, TITLE_GRAB)) }
        return Bounds(if (visible) x else null, if (visible) y else null, w, h, prefs.getBoolean(MAX, false))
    }

    fun save(x: Int, y: Int, width: Int, height: Int, maximized: Boolean) {
        if (maximized) {
            prefs.putBoolean(MAX, true)
            return
        }
        prefs.putInt(X, x)
        prefs.putInt(Y, y)
        prefs.putInt(W, width)
        prefs.putInt(H, height)
        prefs.putBoolean(MAX, false)
    }

    companion object {
        const val DEFAULT_WIDTH = 1180
        const val DEFAULT_HEIGHT = 780
        const val MIN_WIDTH = 480
        const val MIN_HEIGHT = 560
        private const val TITLE_GRAB = 28
        private const val X = "window.x"
        private const val Y = "window.y"
        private const val W = "window.width"
        private const val H = "window.height"
        private const val MAX = "window.maximized"
    }
}
