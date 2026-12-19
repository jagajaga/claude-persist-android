package me.jagajaga.persist.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import me.jagajaga.persist.ui.EnginePicker
import me.jagajaga.persist.ui.PersistTheme
import me.jagajaga.persist.ui.chat.Engines
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** A new chat's "Runs on": every engine signed in on the server, one picked; none at all when only Claude is. */
class EnginePickerTest {
    @get:Rule val rule = createComposeRule()

    private fun show(engines: List<String>, picks: MutableList<String>) {
        rule.setContent {
            PersistTheme {
                var picked by remember { mutableStateOf(Engines.CLAUDE) }
                EnginePicker(engines, picked) { picks += it; picked = it }
            }
        }
    }

    @Test
    fun `three engines, Claude first, and a tap picks one and only one`() {
        val picks = mutableListOf<String>()
        show(Engines.newChatEngines(offerGemini = true, offerCodex = true), picks)
        rule.onNodeWithText("Runs on").assertExists()
        rule.onNodeWithText("Claude").assertIsSelected()
        rule.onNodeWithText("Gemini").assertIsNotSelected()
        rule.onNodeWithText("Codex").assertIsNotSelected()

        rule.onNodeWithText("Codex").performClick()
        rule.onNodeWithText("Codex").assertIsSelected()
        rule.onNodeWithText("Claude").assertIsNotSelected()
        rule.onNodeWithText("Gemini").assertIsNotSelected()

        rule.onNodeWithText("Gemini").performClick()
        rule.onNodeWithText("Gemini").assertIsSelected()
        rule.onNodeWithText("Codex").assertIsNotSelected()
        assertEquals(listOf("codex", "gemini"), picks)
    }

    @Test
    fun `Codex alone beside Claude offers just the two`() {
        show(Engines.newChatEngines(offerGemini = false, offerCodex = true), mutableListOf())
        rule.onNodeWithText("Codex").assertExists()
        assertEquals(0, rule.onAllNodesWithText("Gemini").fetchSemanticsNodes().size)
    }

    @Test
    fun `with only Claude there is nothing to pick`() {
        show(Engines.newChatEngines(offerGemini = false, offerCodex = false), mutableListOf())
        assertEquals(0, rule.onAllNodesWithText("Runs on").fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithText("Claude").fetchSemanticsNodes().size)
    }
}
