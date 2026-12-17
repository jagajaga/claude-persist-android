package me.jagajaga.persist.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/** The board's promises that live in how its screen is written. */
class BoardGuardTest {
    private val source = listOf("BoardScreen.kt", "TalkPanel.kt", "AgentView.kt").joinToString("") { me.jagajaga.persist.SourceTree.find("ui/chat/$it").readText() }

    @Test
    fun `it never attaches to the chat, whose whole stream would then be sent`() {
        for (call in listOf("openChat", "store.events", "store.streaming", "store.thinking")) assertFalse(call, call in source)
    }

    @Test
    fun `every button on it is the same button`() {
        for (other in listOf("OutlinedButton(", "TextButton(", " Button(")) assertFalse(other, other in source)
    }

    @Test
    fun `everything it repeats stops when it leaves the screen`() {
        val loops = Regex("while \\(true\\)").findAll(source).count()
        assertEquals(loops, Regex("repeatOnLifecycle\\(Lifecycle.State.STARTED\\) \\{\\s+while \\(true\\)").findAll(source).count())
    }
}
