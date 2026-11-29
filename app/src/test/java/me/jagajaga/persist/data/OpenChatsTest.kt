package me.jagajaga.persist.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenChatsTest {
    @Test
    fun `a chat opened again over itself stays open when the old screen goes`() {
        val open = OpenChats()
        open.opened("a")
        open.opened("a")
        assertFalse(open.closed("a"))
        assertTrue("a" in open)
        assertTrue(open.closed("a"))
        assertEquals(emptyList<String>(), open.ids())
        assertFalse("already closed", open.closed("a"))
    }
}
