package me.jagajaga.persist.ui

import androidx.compose.ui.unit.dp

/**
 * Whether this is a window with a mouse and a keyboard, or a phone: the one
 * switch behind every size and shape that differs between them. Set once by
 * the [me.jagajaga.persist.Container] from its platform, before anything is drawn.
 */
object Form {
    var desktop = false

    /** Text and the message box stop growing here: longer lines are hard to read. */
    val readingWidth get() = if (desktop) 820.dp else androidx.compose.ui.unit.Dp.Infinity

    /** The corners of a card, wherever it is. */
    val cardCorner get() = if (desktop) 8.dp else 12.dp
    val card get() = androidx.compose.foundation.shape.RoundedCornerShape(cardCorner)

    val tray get() = if (desktop) card else androidx.compose.foundation.shape.RoundedCornerShape(14.dp)

    /** A choice among a few, lit when it is the one. */
    val pill get() = androidx.compose.foundation.shape.RoundedCornerShape(if (desktop) 6.dp else 12.dp)

    /** Between the edge of the window and what is in it. */
    val edge get() = if (desktop) 24.dp else 14.dp
}
