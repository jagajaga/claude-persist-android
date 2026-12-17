package me.jagajaga.persist.desktop

import androidx.compose.ui.unit.dp
import me.jagajaga.persist.ui.ThemeChoice
import java.awt.Desktop
import java.awt.desktop.AppReopenedListener
import java.awt.desktop.QuitStrategy
import javax.swing.JFrame

/** The parts of the window and menus that belong to macOS. */
object MacChrome {
    /** The height of a Mac title bar, where the traffic lights sit. */

    fun appearance(theme: ThemeChoice): String = if (theme.scheme.dark) "NSAppearanceNameDarkAqua" else "NSAppearanceNameAqua"

    /** The app draws its own title strip under transparent window chrome (PaneBar and the sidebar leave room for its buttons). */
    fun unifiedTitleBar(window: JFrame) {
        val root = window.rootPane
        root.putClientProperty("apple.awt.fullWindowContent", true)
        root.putClientProperty("apple.awt.transparentTitleBar", true)
        root.putClientProperty("apple.awt.windowTitleVisible", false)
    }

    /** The window's own appearance follows a theme chosen in Settings at once, not only at the next launch. */
    fun windowAppearance(window: JFrame, theme: ThemeChoice) {
        runCatching { window.rootPane.putClientProperty("apple.awt.windowAppearance", appearance(theme)) }
    }

    fun appHandlers(onAbout: () -> Unit, onSettings: () -> Unit, onReopen: () -> Unit, onQuit: () -> Unit) {
        if (!Desktop.isDesktopSupported()) return
        val d = Desktop.getDesktop()
        runCatching { d.setAboutHandler { onAbout() } }
        runCatching { d.setPreferencesHandler { onSettings() } }
        runCatching { d.setQuitStrategy(QuitStrategy.NORMAL_EXIT) }
        runCatching {
            d.setQuitHandler { _, response ->
                onQuit()
                response.performQuit()
            }
        }
        runCatching { d.addAppEventListener(AppReopenedListener { onReopen() }) }
    }
}
