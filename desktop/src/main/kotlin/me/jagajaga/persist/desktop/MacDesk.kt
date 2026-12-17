package me.jagajaga.persist.desktop

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.jagajaga.persist.platform.Desk
import me.jagajaga.persist.ui.Palette
import java.awt.Cursor
import java.awt.Frame
import java.awt.MouseInfo
import javax.swing.JFrame

/** What a desktop window adds to the shared screens: dragging it by its top, scrollbars, the pointer. */
class MacDesk(private val mac: Boolean) : Desk {
    /** The one window, once it is up. */
    var window: JFrame? = null

    /** Past the Mac's three buttons. */
    override val buttonsInset: Dp get() = if (mac) 78.dp else 0.dp

    @Composable
    override fun Modifier.movesWindow(): Modifier = pointerInput(Unit) {
        var lastClick = 0L
        awaitEachGesture {
            // Only what nothing under the pointer took: a tab or a button there still works.
            val down = awaitFirstDown()
            if (!currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
            val frame = window ?: return@awaitEachGesture
            val from = MouseInfo.getPointerInfo()?.location ?: return@awaitEachGesture
            val at = frame.location
            var moved = false
            while (true) {
                val event = awaitPointerEvent()
                if (event.changes.none { it.id == down.id && it.pressed }) break
                val now = MouseInfo.getPointerInfo()?.location ?: continue
                if (!moved && now.distance(from) < 3) continue
                moved = true
                if (frame.extendedState and Frame.MAXIMIZED_BOTH != 0) frame.extendedState = Frame.NORMAL
                frame.setLocation(at.x + now.x - from.x, at.y + now.y - from.y)
                event.changes.forEach { it.consume() }
            }
            if (moved) return@awaitEachGesture
            if (down.uptimeMillis - lastClick < DOUBLE_CLICK_MS) {
                zoom(frame)
                lastClick = 0L
            } else {
                lastClick = down.uptimeMillis
            }
        }
    }

    override fun Modifier.resizePointer(): Modifier = pointerHoverIcon(PointerIcon(Cursor(Cursor.E_RESIZE_CURSOR)))

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    override val dialog get() = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, scrimColor = Palette.scrim)

    @Composable
    private fun style() = defaultScrollbarStyle().copy(thickness = 7.dp, unhoverColor = Palette.muted.copy(alpha = 0.28f), hoverColor = Palette.muted.copy(alpha = 0.6f))

    @Composable
    override fun BoxScope.Scrollbar(state: LazyListState) =
        VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(2.dp), style = style())

    @Composable
    override fun BoxScope.Scrollbar(state: ScrollState) =
        VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(2.dp), style = style())

    /** Drawn at the foot of the sidebar; the app puts its updater's word here. */
    var notice: @Composable () -> Unit = {}

    @Composable
    override fun UpdateNotice() = notice()

    companion object {
        private const val DOUBLE_CLICK_MS = 400L

        fun zoom(frame: JFrame) {
            frame.extendedState = if (frame.extendedState and Frame.MAXIMIZED_BOTH != 0) Frame.NORMAL else Frame.MAXIMIZED_BOTH
        }
    }
}
