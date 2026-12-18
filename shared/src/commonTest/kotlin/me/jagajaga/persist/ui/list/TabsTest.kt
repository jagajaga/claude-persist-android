package me.jagajaga.persist.ui.list

import org.junit.Assert.assertEquals
import org.junit.Test

class TabsTest {
    @Test
    fun `opening adds to the end once`() {
        assertEquals(listOf("a", "b"), Tabs.open(listOf("a"), "b"))
        assertEquals(listOf("a", "b"), Tabs.open(listOf("a", "b"), "a"))
    }

    @Test
    fun `closing the tab in view moves to its right, or left at the end`() {
        assertEquals(listOf("a", "c") to "c", Tabs.close(listOf("a", "b", "c"), "b", current = "b"))
        assertEquals(listOf("a", "b") to "b", Tabs.close(listOf("a", "b", "c"), "c", current = "c"))
        assertEquals(emptyList<String>() to null, Tabs.close(listOf("a"), "a", current = "a"))
    }

    @Test
    fun `closing another tab leaves you where you are`() {
        assertEquals(listOf("b", "c") to "c", Tabs.close(listOf("a", "b", "c"), "a", current = "c"))
    }

    @Test
    fun `a deleted chat drops out of the tabs`() {
        assertEquals(listOf("a"), Tabs.existing(listOf("a", "gone"), setOf("a", "b")))
        assertEquals(listOf("a", "gone"), Tabs.existing(listOf("a", "gone"), emptySet()))
    }

    /** The bug: the chat a screen was opened on came straight back when you closed its tab. */
    @Test
    fun `the tab a screen was opened on stays closed once closed`() {
        val start = "c"
        var saved = Tabs.open(listOf("a", "b"), start)
        val (left, next) = Tabs.close(saved, start, current = start)
        saved = left
        assertEquals(listOf("a", "b"), Tabs.visible(saved, start, startSaved = true, known = setOf("a", "b", "c")))
        assertEquals("b", next)
    }

    @Test
    fun `before it is saved, the chat opened on is shown already`() {
        assertEquals(listOf("a", "c"), Tabs.visible(listOf("a"), "c", startSaved = false, known = emptySet()))
    }

    @Test
    fun `a dragged tab lands where it is dropped`() {
        assertEquals(listOf("b", "c", "a"), Tabs.move(listOf("a", "b", "c"), "a", 2))
        assertEquals(listOf("c", "a", "b"), Tabs.move(listOf("a", "b", "c"), "c", 0))
        assertEquals(listOf("a", "b", "c"), Tabs.move(listOf("a", "b", "c"), "b", 1))
        assertEquals(listOf("b", "c", "a"), Tabs.move(listOf("a", "b", "c"), "a", 99))
        assertEquals(listOf("a", "b"), Tabs.move(listOf("a", "b"), "gone", 0))
    }

    @Test
    fun `cmd and a number picks that tab, and nine the last`() {
        val tabs = listOf("a", "b", "c")
        assertEquals("a", Tabs.pick(tabs, 1))
        assertEquals("c", Tabs.pick(tabs, 3))
        assertEquals(null, Tabs.pick(tabs, 4))
        assertEquals("c", Tabs.pick(tabs, 9))
        assertEquals("l", Tabs.pick(('a'..'l').map { "$it" }, 9))
        assertEquals(null, Tabs.pick(emptyList(), 9))
    }

    @Test
    fun `a reopened tab goes back where it was`() {
        assertEquals(listOf("a", "b", "c"), Tabs.reopen(listOf("a", "c"), "b", 1))
        assertEquals(listOf("a", "b"), Tabs.reopen(listOf("a"), "b", 5))
        assertEquals(listOf("a", "b"), Tabs.reopen(listOf("a", "b"), "b", 0))
    }

    @Test
    fun `tabs share the room between the narrowest and the widest`() {
        assertEquals(225f, Tabs.width(1000f, 3, 76f, 225f, 2f), 0.01f)
        assertEquals((600f - 2f * 4) / 5, Tabs.width(600f, 5, 76f, 225f, 2f), 0.01f)
        assertEquals(76f, Tabs.width(600f, 20, 76f, 225f, 2f), 0.01f)
    }
}

