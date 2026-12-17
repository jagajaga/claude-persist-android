package me.jagajaga.persist.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutTest {
    @Test
    fun `a desktop window splits from the list plus the narrowest chat on`() {
        assertEquals(840.dp, Layout.TWO_PANE_FROM)
        assertFalse(Layout.twoPane(839.dp, platformAllows = true))
        assertTrue(Layout.twoPane(840.dp, platformAllows = true))
        assertTrue(Layout.twoPane(900.dp, platformAllows = true))
        assertTrue(Layout.twoPane(1280.dp, platformAllows = true))
    }

    @Test
    fun `a phone keeps one screen at any width`() {
        assertFalse(Layout.twoPane(360.dp, platformAllows = false))
        assertFalse(Layout.twoPane(1280.dp, platformAllows = false))
    }

    @Test
    fun `beside the list the chat keeps a readable width`() {
        assertTrue(Layout.TWO_PANE_FROM - Layout.LIST_WIDTH >= Layout.CHAT_MIN_WIDTH)
    }
}
