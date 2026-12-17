package me.jagajaga.persist.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp

/**
 * How a desktop window divides: a sidebar the user sizes, and the rest. A
 * window too narrow for both keeps the sidebar out of the way until it is
 * asked for. A phone has no sidebar at any width.
 */
object Layout {
    val SIDEBAR_MIN: Dp = 210.dp
    val SIDEBAR_MAX: Dp = 420.dp

    /** From this window width on, the sidebar stands beside what is open. */
    val SIDEBAR_FROM: Dp = 760.dp

    /** Forms like Settings stop growing here on a wide window. */
    val SETTINGS_MAX_WIDTH: Dp = 640.dp

    fun sidebarFits(window: Dp): Boolean = window >= SIDEBAR_FROM

    fun sidebarWidth(wanted: Dp): Dp = wanted.coerceIn(SIDEBAR_MIN, SIDEBAR_MAX)
}
