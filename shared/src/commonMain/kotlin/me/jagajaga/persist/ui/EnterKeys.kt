package me.jagajaga.persist.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import me.jagajaga.persist.platform.LocalContainer

/*
 * At a desktop's keyboard Enter sends what you wrote, and Cmd+Enter (or Shift,
 * Ctrl or Option with it) starts a new line. A phone's Enter stays a new line:
 * there the button sends.
 */

/** Enter sends from this message box, where the platform's Enter does that. */
@Composable
fun Modifier.enterSends(state: TextFieldState, onSend: () -> Unit): Modifier = enterKeys(
    // Enter that picks a word while typing Japanese, say, belongs to that word.
    busy = { state.composition != null },
    onEnter = onSend,
    onNewLine = {
        state.edit {
            val at = selection
            replace(at.min, at.max, "\n")
            selection = TextRange(at.min + 1)
        }
    },
)

/** The same, for a field holding its own value. */
@Composable
fun Modifier.enterSends(value: TextFieldValue, onValueChange: (TextFieldValue) -> Unit, onSend: () -> Unit): Modifier = enterKeys(
    busy = { value.composition != null },
    onEnter = onSend,
    onNewLine = {
        val at = value.selection
        onValueChange(TextFieldValue(value.text.replaceRange(at.min, at.max, "\n"), TextRange(at.min + 1)))
    },
)

/** Enter in a dialog's one-line field does what its button does. */
@Composable
fun Modifier.enterConfirms(enabled: Boolean = true, onEnter: () -> Unit): Modifier =
    enterKeys(busy = { false }, onEnter = { if (enabled) onEnter() }, onNewLine = {})

@Composable
private fun Modifier.enterKeys(busy: () -> Boolean, onEnter: () -> Unit, onNewLine: () -> Unit): Modifier {
    if (!LocalContainer.current.platform.enterSends) return this
    return onPreviewKeyEvent { event ->
        if (!event.isEnter() || busy()) return@onPreviewKeyEvent false
        if (event.type == KeyEventType.KeyDown) {
            if (event.isMetaPressed || event.isShiftPressed || event.isCtrlPressed || event.isAltPressed) onNewLine() else onEnter()
        }
        true
    }
}

private fun KeyEvent.isEnter() = key == Key.Enter || key == Key.NumPadEnter
