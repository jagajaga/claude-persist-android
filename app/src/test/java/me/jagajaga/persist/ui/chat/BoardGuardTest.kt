package me.jagajaga.persist.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/** The board's promises that live in how its screen is written. */
class BoardGuardTest {
    private val folder = File("src/main/java/me/jagajaga/persist/ui/chat")
    private val source = File(folder, "BoardScreen.kt").readText() + File(folder, "TalkPanel.kt").readText() + File(folder, "AgentView.kt").readText()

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
