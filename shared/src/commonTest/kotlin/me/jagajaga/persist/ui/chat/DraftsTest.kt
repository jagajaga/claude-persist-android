package me.jagajaga.persist.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DraftsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `what was typed is there after a restart, and what was sent is not`() {
        val file = File(tmp.root, "data/drafts.json")
        Drafts.keepIn(file)
        Drafts.put("a", "half a \"thought\"\nand more")
        Drafts.put("b", "sent in a moment")
        Drafts.put("b", "")
        Drafts.keepIn(file) // the next start reads it afresh
        assertEquals("half a \"thought\"\nand more", Drafts.get("a"))
        assertEquals("", Drafts.get("b"))
    }

    @Test
    fun `a file that can't be read starts empty`() {
        val file = tmp.newFile("drafts.json").apply { writeText("{broken") }
        Drafts.keepIn(file)
        assertEquals("", Drafts.get("a"))
        Drafts.put("a", "x")
        Drafts.keepIn(file)
        assertEquals("x", Drafts.get("a"))
    }
}
