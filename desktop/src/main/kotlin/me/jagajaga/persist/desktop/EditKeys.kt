package me.jagajaga.persist.desktop

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.Window
import java.awt.event.KeyEvent

/**
 * The Edit menu's Cut, Copy, Paste… do what their keys do in the focused
 * field. Compose's text fields know the keys, not the menu, so a menu click
 * is turned into the key press. When the key itself was pressed, the field
 * already got it: the menu item, fired by the same press, then does nothing,
 * or a paste would land twice.
 */
object EditKeys {
    @Volatile private var lastRealKey: Pair<Key, Long>? = null
    @Volatile private var sending = false
    private val scope = CoroutineScope(Dispatchers.Main)

    /** Every key the window sees, so a menu item fired by a real press knows it. */
    fun seen(event: androidx.compose.ui.input.key.KeyEvent) {
        if (sending || event.type != KeyEventType.KeyDown) return
        if (event.isMetaPressed || event.isCtrlPressed) lastRealKey = event.key to System.nanoTime()
    }

    fun send(window: Window, key: Key, shift: Boolean = false) {
        val asked = System.nanoTime()
        scope.launch {
            // The real press reaches the window just before or after its menu item: wait a moment and look.
            delay(80)
            if (!shouldSend(lastRealKey, key, asked)) return@launch
            press(window, code(key), shift)
        }
    }

    fun shouldSend(lastReal: Pair<Key, Long>?, key: Key, askedAt: Long): Boolean =
        !(lastReal != null && lastReal.first == key && kotlin.math.abs(lastReal.second - askedAt) < 250_000_000L)

    private fun code(key: Key): Int = when (key) {
        Key.Z -> KeyEvent.VK_Z
        Key.X -> KeyEvent.VK_X
        Key.C -> KeyEvent.VK_C
        Key.V -> KeyEvent.VK_V
        Key.A -> KeyEvent.VK_A
        else -> KeyEvent.VK_UNDEFINED
    }

    private fun press(window: Window, code: Int, shift: Boolean) {
        val target = window.mostRecentFocusOwner ?: window
        val mac = System.getProperty("os.name").orEmpty().lowercase().startsWith("mac")
        var mods = if (mac) KeyEvent.META_DOWN_MASK else KeyEvent.CTRL_DOWN_MASK
        if (shift) mods = mods or KeyEvent.SHIFT_DOWN_MASK
        val now = System.currentTimeMillis()
        sending = true
        try {
            target.dispatchEvent(KeyEvent(target, KeyEvent.KEY_PRESSED, now, mods, code, KeyEvent.CHAR_UNDEFINED))
            target.dispatchEvent(KeyEvent(target, KeyEvent.KEY_RELEASED, now, mods, code, KeyEvent.CHAR_UNDEFINED))
        } finally {
            sending = false
        }
    }
}
