package me.jagajaga.persist.desktop

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowState
import me.jagajaga.persist.AppCommand
import me.jagajaga.persist.Container
import me.jagajaga.persist.ui.Palette
import me.jagajaga.persist.ui.ThemeChoice
import me.jagajaga.persist.ui.viewer.LinkRouter
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skiko.SkiaLayer
import java.awt.Component
import java.awt.Container as AwtContainer
import java.awt.EventQueue
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.io.File
import javax.swing.JFrame

/**
 * A way to drive the running app from a script, for screenshots on a Mac
 * that can't be clicked remotely: off unless CLAUDE_PERSIST_DRIVER names a
 * folder. Each line written to <folder>/commands is done in turn, and a
 * snapshot is the window's own pixels, read from its Skia layer -- the app
 * as it really draws on that Mac, without the screen-recording permission
 * a screen capture needs.
 *
 *   size 1280 800 | theme light|vs-dark | new | settings | back | close
 *   chat <id> | view <server path> | login | click <x> <y> | type <text>
 *   do <AppCommand> | menu <x> <y> (right click) | over <x> <y> (the mouse there)
 *   drag <x> <y> <to x> <to y>
 *   key [cmd+|shift+]escape|enter|tab | wait <ms> | snap <name>
 */
class Driver(private val dir: File, private val c: Container, private val window: () -> JFrame?, private val state: WindowState) {
    fun start() {
        val commands = File(dir, "commands")
        Thread({
            var done = 0
            while (true) {
                val lines = runCatching { commands.readLines() }.getOrDefault(emptyList())
                while (done < lines.size) {
                    val line = lines[done++].trim()
                    if (line.isNotEmpty()) runCatching { run(line) }.onFailure { log("$line: $it") }.onSuccess { log("ok $line") }
                }
                Thread.sleep(200)
            }
        }, "driver").apply { isDaemon = true }.start()
    }

    private fun log(s: String) = runCatching { File(dir, "driver.log").appendText(s + "\n") }

    private fun run(line: String) {
        val words = line.split(' ', limit = 2)
        val arg = words.getOrElse(1) { "" }
        when (words[0]) {
            "size" -> {
                val (w, h) = arg.split(' ').map { it.toInt() }
                ui { state.size = DpSize(w.dp, h.dp) }
            }
            "theme" -> ui {
                Palette.theme = ThemeChoice.of(arg)
                c.settings.theme = Palette.theme.id
            }
            "new" -> c.commands.tryEmit(AppCommand.NewChat)
            "settings" -> c.commands.tryEmit(AppCommand.Settings)
            "back" -> c.commands.tryEmit(AppCommand.Back)
            "close" -> c.commands.tryEmit(AppCommand.CloseChat)
            "chat" -> c.pendingOpen.value = arg
            "view" -> ui { LinkRouter.open(arg) }
            "login" -> c.commands.tryEmit(AppCommand.SignIn)
            "click" -> {
                val (x, y) = arg.split(' ').map { it.toInt() }
                mouse(x, y)
            }
            "type" -> ui { arg.forEach { ch -> keyTyped(ch) } }
            "key" -> ui {
                key(
                    when (arg.substringAfter('+')) {
                        "escape" -> KeyEvent.VK_ESCAPE
                        "enter" -> KeyEvent.VK_ENTER
                        "tab" -> KeyEvent.VK_TAB
                        else -> error("key $arg")
                    },
                    when (arg.substringBefore('+', "")) {
                        "cmd" -> InputEvent.META_DOWN_MASK
                        "shift" -> InputEvent.SHIFT_DOWN_MASK
                        else -> 0
                    },
                )
            }
            "do" -> c.commands.tryEmit(AppCommand.valueOf(arg))
            "menu" -> {
                val (x, y) = arg.split(' ').map { it.toInt() }
                mouse(x, y, right = true)
            }
            "over" -> {
                val (x, y) = arg.split(' ').map { it.toInt() }
                mouse(x, y, press = false)
            }
            "drag" -> {
                val (x1, y1, x2, y2) = arg.split(' ').map { it.toInt() }
                drag(x1, y1, x2, y2)
            }
            "wait" -> Thread.sleep(arg.toLong())
            "snap" -> snap(File(dir, "$arg.png"))
            else -> error("unknown")
        }
    }

    private fun ui(block: () -> Unit) = EventQueue.invokeAndWait(block)

    private fun layer(): SkiaLayer? {
        fun find(c: Component): SkiaLayer? = when (c) {
            is SkiaLayer -> c
            is AwtContainer -> c.components.firstNotNullOfOrNull { find(it) }
            else -> null
        }
        return window()?.let { find(it) }
    }

    private fun snap(file: File) {
        var bytes: ByteArray? = null
        ui {
            val bitmap = layer()?.screenshot() ?: error("no Skia layer")
            bytes = Image.makeFromBitmap(bitmap).encodeToData(EncodedImageFormat.PNG)?.bytes
        }
        file.writeBytes(bytes ?: error("no pixels"))
    }

    /** A click at window content coordinates (points), straight to the layer: in-process, so no permission is needed. */
    private fun mouse(x: Int, y: Int, right: Boolean = false, press: Boolean = true) {
        ui {
            val layer = layer() ?: error("no Skia layer")
            // The component that really listens is inside the layer (its canvas).
            val target = javax.swing.SwingUtilities.getDeepestComponentAt(layer, x, y) ?: layer
            val at = javax.swing.SwingUtilities.convertPoint(layer, x, y, target)
            log("click target ${target.javaClass.name} at $at in layer ${layer.width}x${layer.height}")
            val now = System.currentTimeMillis()
            val down = if (right) InputEvent.BUTTON3_DOWN_MASK else InputEvent.BUTTON1_DOWN_MASK
            val button = if (right) MouseEvent.BUTTON3 else MouseEvent.BUTTON1
            for ((id, count) in listOf(MouseEvent.MOUSE_MOVED to 0, MouseEvent.MOUSE_PRESSED to 1, MouseEvent.MOUSE_RELEASED to 1, MouseEvent.MOUSE_CLICKED to 1).take(if (press) 4 else 1)) {
                val mods = if (id == MouseEvent.MOUSE_MOVED) 0 else down
                target.dispatchEvent(MouseEvent(target, id, now, if (id == MouseEvent.MOUSE_RELEASED || id == MouseEvent.MOUSE_CLICKED) 0 else mods, at.x, at.y, count, false, if (id == MouseEvent.MOUSE_MOVED) MouseEvent.NOBUTTON else button))
            }
        }
    }

    /** Press at the first point, move to the second, let go. */
    private fun drag(x1: Int, y1: Int, x2: Int, y2: Int) = ui {
        val layer = layer() ?: error("no Skia layer")
        val target = javax.swing.SwingUtilities.getDeepestComponentAt(layer, x1, y1) ?: layer
        fun send(id: Int, x: Int, y: Int, mods: Int) {
            val at = javax.swing.SwingUtilities.convertPoint(layer, x, y, target)
            target.dispatchEvent(MouseEvent(target, id, System.currentTimeMillis(), mods, at.x, at.y, 1, false, if (id == MouseEvent.MOUSE_MOVED) MouseEvent.NOBUTTON else MouseEvent.BUTTON1))
        }
        send(MouseEvent.MOUSE_MOVED, x1, y1, 0)
        send(MouseEvent.MOUSE_PRESSED, x1, y1, InputEvent.BUTTON1_DOWN_MASK)
        for (i in 1..10) send(MouseEvent.MOUSE_DRAGGED, x1 + (x2 - x1) * i / 10, y1 + (y2 - y1) * i / 10, InputEvent.BUTTON1_DOWN_MASK)
        send(MouseEvent.MOUSE_RELEASED, x2, y2, 0)
    }

    private fun keyTyped(ch: Char) {
        val target = window()?.mostRecentFocusOwner ?: layer() ?: return
        val now = System.currentTimeMillis()
        target.dispatchEvent(KeyEvent(target, KeyEvent.KEY_TYPED, now, 0, KeyEvent.VK_UNDEFINED, ch))
    }

    private fun key(code: Int, mods: Int = 0) {
        val target = window()?.mostRecentFocusOwner ?: layer() ?: return
        val now = System.currentTimeMillis()
        target.dispatchEvent(KeyEvent(target, KeyEvent.KEY_PRESSED, now, mods, code, KeyEvent.CHAR_UNDEFINED))
        // As a real press of Enter does, which also types its character.
        if (code == KeyEvent.VK_ENTER) target.dispatchEvent(KeyEvent(target, KeyEvent.KEY_TYPED, now, mods, KeyEvent.VK_UNDEFINED, '\n'))
        target.dispatchEvent(KeyEvent(target, KeyEvent.KEY_RELEASED, now, mods, code, KeyEvent.CHAR_UNDEFINED))
    }
}
