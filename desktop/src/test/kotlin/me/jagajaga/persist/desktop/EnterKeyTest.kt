package me.jagajaga.persist.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.TextField
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import me.jagajaga.persist.platform.LocalContainer
import me.jagajaga.persist.ui.PersistTheme
import me.jagajaga.persist.ui.enterConfirms
import me.jagajaga.persist.ui.enterSends
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** At the Mac's keyboard Enter sends and Cmd+Enter starts a new line where the cursor is. */
@OptIn(ExperimentalTestApi::class)
class EnterKeyTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private val state = TextFieldState("one two", TextRange(3))
    private var value by mutableStateOf(TextFieldValue("one two", TextRange(3)))
    private val sent = mutableListOf<String>()

    private fun show() {
        val app = DesktopApp(DesktopPaths(home = tmp.root, os = "Linux", env = emptyMap()))
        rule.setContent {
            PersistTheme {
                CompositionLocalProvider(LocalContainer provides app.container) {
                    Column {
                        BasicTextField(state, Modifier.fillMaxWidth().testTag("message").enterSends(state) { sent += state.text.toString(); state.clearText() })
                        TextField(value, { value = it }, Modifier.testTag("answer").enterSends(value, { value = it }) { sent += value.text })
                        TextField(value, { value = it }, Modifier.testTag("name").enterConfirms { sent += "confirmed" }, singleLine = true)
                    }
                }
            }
        }
    }

    private fun press(tag: String, key: Key, with: Key? = null) {
        rule.onNodeWithTag(tag).performKeyInput { if (with == null) pressKey(key) else withKeyDown(with) { pressKey(key) } }
        rule.waitForIdle()
    }

    private fun focus(tag: String) {
        rule.onNodeWithTag(tag).performClick()
        rule.runOnIdle {
            state.edit { selection = TextRange(3) }
            value = value.copy(selection = TextRange(3))
        }
    }

    @Test
    fun `enter sends the message and leaves no line behind`() {
        show()
        for (key in listOf(Key.Enter, Key.NumPadEnter)) {
            rule.runOnIdle { state.edit { replace(0, length, "one two") } }
            focus("message")
            press("message", key)
            assertEquals("one two", sent.last())
            assertEquals("", state.text.toString())
        }
        assertEquals(2, sent.size)
    }

    @Test
    fun `cmd or shift with enter starts one new line at the cursor and sends nothing`() {
        show()
        for (with in listOf(Key.MetaLeft, Key.ShiftLeft)) {
            rule.runOnIdle { state.edit { replace(0, length, "one two") } }
            focus("message")
            press("message", Key.Enter, with)
            assertEquals("one\n two", state.text.toString())
            assertEquals(TextRange(4), state.selection)
        }
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `the answer box does the same`() {
        show()
        focus("answer")
        press("answer", Key.Enter, Key.MetaLeft)
        assertEquals("one\n two", value.text)
        assertEquals(TextRange(4), value.selection)
        assertEquals(emptyList<String>(), sent)
        press("answer", Key.Enter)
        assertEquals(listOf("one\n two"), sent)
    }

    @Test
    fun `enter in a dialog's field confirms it`() {
        show()
        focus("name")
        press("name", Key.Enter)
        assertEquals(listOf("confirmed"), sent)
    }
}
