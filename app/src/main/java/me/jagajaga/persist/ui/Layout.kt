package me.jagajaga.persist.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * One screen at a time, or the chat list beside the open chat. A phone keeps
 * one screen whatever its width; a desktop window splits once there is room
 * for the list and a chat that still reads like a chat, and joins again when
 * it is narrowed below that.
 */
object Layout {
    /** The chat list's column when it sits beside a chat. */
    val LIST_WIDTH: Dp = 360.dp

    /** The narrowest the open chat may be beside the list. */
    val CHAT_MIN_WIDTH: Dp = 480.dp

    /** From this window width on, two panes. */
    val TWO_PANE_FROM: Dp = LIST_WIDTH + CHAT_MIN_WIDTH

    /** Forms like Settings stop growing here on a wide window. */
    val SETTINGS_MAX_WIDTH: Dp = 640.dp

    fun twoPane(width: Dp, platformAllows: Boolean): Boolean = platformAllows && width >= TWO_PANE_FROM
}
