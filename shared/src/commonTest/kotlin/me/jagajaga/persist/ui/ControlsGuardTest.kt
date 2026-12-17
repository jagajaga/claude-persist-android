package me.jagajaga.persist.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Buttons, menus, switches and dialogs have one shape each per form, phone or
 * desktop, and Controls.kt is where they get it. A screen that takes
 * Material's own instead shows a phone's control in a desktop window.
 */
class ControlsGuardTest {
    private val own = "Button|OutlinedButton|TextButton|IconButton|DropdownMenu|DropdownMenuItem|ModalBottomSheet|AlertDialog|Switch"
    private val material = Regex("""androidx\.compose\.material3\.(\*|($own)\b)""")

    @Test
    fun `no screen uses Material's own control`() {
        val sources = me.jagajaga.persist.SourceTree.kotlin
        // Sources for the phone alone may: they are never in a desktop window.
        val shared = sources.filter { "/app/src/main/" !in it.absoluteFile.normalize().invariantSeparatorsPath }
        assertTrue("sources not found", shared.size > 20)
        val offenders = shared.filter { it.name != "Controls.kt" }.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, line -> if (material.containsMatchIn(line)) "${f.name}:${i + 1}: ${line.trim()}" else null }
        }
        assertEquals("use the one in Controls.kt", emptyList<String>(), offenders)
    }

    @Test
    fun `the guard sees an import and a full name, and leaves the rest`() {
        for (line in listOf("import androidx.compose.material3.Button", "    androidx.compose.material3.Switch(", "import androidx.compose.material3.*")) assertTrue(line, material.containsMatchIn(line))
        for (line in listOf("import androidx.compose.material3.ButtonDefaults", "import me.jagajaga.persist.ui.Button")) assertTrue(line, !material.containsMatchIn(line))
    }
}
