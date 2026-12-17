package me.jagajaga.persist.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember

/**
 * Back on a desktop is Escape (and Cmd+[): the innermost screen that asked
 * for it gets it first, as the phone's back gesture goes to the innermost
 * BackHandler. Nothing asked: the app goes back a screen.
 */
object BackDispatch {
    class Handler(var enabled: Boolean, var onBack: () -> Unit)

    private val handlers = mutableListOf<Handler>()

    @Synchronized
    fun add(h: Handler) { handlers += h }

    @Synchronized
    fun remove(h: Handler) { handlers -= h }

    /** True if a screen took it. */
    fun dispatch(): Boolean {
        val h = synchronized(this) { handlers.lastOrNull { it.enabled } } ?: return false
        h.onBack()
        return true
    }

    @Composable
    fun Register(enabled: Boolean, onBack: () -> Unit) {
        val h = remember { Handler(enabled, onBack) }
        SideEffect {
            h.enabled = enabled
            h.onBack = onBack
        }
        DisposableEffect(h) {
            add(h)
            onDispose { remove(h) }
        }
    }
}
