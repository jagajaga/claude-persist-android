package me.jagajaga.persist.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.jagajaga.persist.ui.Palette
import me.jagajaga.persist.ui.Type

/** The phone's toast: a line near the top of the window, clear of the message box, that goes by itself. */
object Toasts {
    private data class Shown(val text: String, val long: Boolean, val at: Long = System.nanoTime())

    private var current by mutableStateOf<Shown?>(null)

    fun show(text: String, long: Boolean) {
        current = Shown(text, long)
    }

    @Composable
    fun BoxScope.Host() {
        val shown = current
        // Still worded while it fades out.
        val last = androidx.compose.runtime.remember { arrayOf("") }
        if (shown != null) last[0] = shown.text
        LaunchedEffect(shown) {
            if (shown == null) return@LaunchedEffect
            delay(if (shown.long) 3500 else 2000)
            if (current == shown) current = null
        }
        AnimatedVisibility(
            visible = shown != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 52.dp),
        ) {
            Box(
                Modifier.widthIn(max = 520.dp)
                    .background(Palette.text, RoundedCornerShape(8.dp))
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                Text(last[0], style = Type.small.copy(color = Palette.page))
            }
        }
    }
}
