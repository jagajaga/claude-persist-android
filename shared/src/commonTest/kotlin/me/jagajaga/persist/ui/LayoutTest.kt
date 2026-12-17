package me.jagajaga.persist.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutTest {
    @Test
    fun `a sidebar stands beside the chat only where both fit`() {
        assertFalse(Layout.sidebarFits(759.dp))
        assertTrue(Layout.sidebarFits(760.dp))
        assertTrue(Layout.sidebarFits(1280.dp))
        // At the narrowest such window, with the widest sidebar, a chat still has room.
        assertTrue(Layout.SIDEBAR_FROM - Layout.SIDEBAR_MAX >= 340.dp)
    }

    @Test
    fun `a sidebar is dragged only between its narrowest and widest`() {
        assertEquals(Layout.SIDEBAR_MIN, Layout.sidebarWidth(10.dp))
        assertEquals(300.dp, Layout.sidebarWidth(300.dp))
        assertEquals(Layout.SIDEBAR_MAX, Layout.sidebarWidth(4000.dp))
    }
}
