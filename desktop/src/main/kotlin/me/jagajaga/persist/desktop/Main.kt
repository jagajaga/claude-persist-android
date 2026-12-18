package me.jagajaga.persist.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberDialogState
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import me.jagajaga.persist.AppCommand
import me.jagajaga.persist.Container
import me.jagajaga.persist.Settings
import me.jagajaga.persist.notify.AppVisibility
import me.jagajaga.persist.notify.Notices
import me.jagajaga.persist.platform.LocalContainer
import me.jagajaga.persist.ui.Palette
import me.jagajaga.persist.ui.PersistTheme
import me.jagajaga.persist.ui.Root
import me.jagajaga.persist.ui.ThemeChoice
import me.jagajaga.persist.ui.Type
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.Rectangle

/** The desktop app's long-lived parts, made once before the first window. */
class DesktopApp(val paths: DesktopPaths = DesktopPaths()) {
    val prefs = FilePrefs(paths.settings)
    val settings = Settings(prefs)
    val cookies = CookieStore(paths.cookies)
    val platform = DesktopPlatform(paths, cookies)
    val container = Container(settings, paths.data, platform, cookie = { cookies.header(settings.baseUrl) })
    val window = WindowMemory(prefs)

    init {
        me.jagajaga.persist.ui.chat.Drafts.keepIn(java.io.File(paths.data, "drafts.json"))
    }

    val updater = MacVersion.of(DesktopPlatform.appVersion()).let { version ->
        val updates = java.io.File(paths.cache, "updates")
        Updater(
            container.scope,
            MacInstall(MacInstall.running(), version, updates),
            version,
            updates,
            fetch = { url, target, progress -> container.downloads.download(url, target, withLogin = false, onProgress = progress) },
            releases = System.getenv("CLAUDE_PERSIST_RELEASES"),
        )
    }.also { platform.updater = it }

    /** Connected for as long as the app runs, hearing every chat, which is what notifications come from. */
    fun start() {
        container.store.wantFeed(true)
        container.onForeground()
        container.scope.launch {
            container.store.incoming.collect { (sessionId, event) -> runCatching { Notices.maybePost(container, sessionId, event) } }
        }
        updater.start()
    }
}

fun main() {
    val paths = DesktopPaths()
    paths.support.mkdirs()
    val app = DesktopApp(paths)
    // The chosen theme before the first frame, and before AWT starts: the Mac's
    // own parts of the window (menus, dialogs, title bar) take its appearance.
    Palette.theme = ThemeChoice.of(app.settings.theme)
    if (paths.isMac) {
        System.setProperty("apple.awt.application.appearance", MacChrome.appearance(Palette.theme))
        System.setProperty("apple.awt.application.name", DesktopPaths.APP)
    }
    app.start()
    val c = app.container

    application {
        var visible by remember { mutableStateOf(true) }
        var about by remember { mutableStateOf(false) }
        val bounds = remember { app.window.load(screens()) }
        val state = rememberWindowState(
            placement = if (bounds.maximized) WindowPlacement.Maximized else WindowPlacement.Floating,
            position = if (bounds.x != null && bounds.y != null) WindowPosition(bounds.x.dp, bounds.y.dp) else WindowPosition(Alignment.Center),
            size = DpSize(bounds.width.dp, bounds.height.dp),
        )
        @OptIn(FlowPreview::class)
        LaunchedEffect(state) {
            snapshotFlow { Triple(state.position, state.size, state.placement) }.debounce(400).collect { (p, s, placement) ->
                if (p is WindowPosition.Absolute) {
                    app.window.save(p.x.value.toInt(), p.y.value.toInt(), s.width.value.toInt(), s.height.value.toInt(), placement == WindowPlacement.Maximized)
                }
            }
        }
        // The Mac's application menu: About, Settings… (Cmd+,), Quit (Cmd+Q); a click on the Dock icon shows the window again.
        LaunchedEffect(Unit) {
            MacChrome.appHandlers(
                onAbout = { about = true; visible = true },
                onSettings = { visible = true; c.commands.tryEmit(AppCommand.Settings) },
                onReopen = { visible = true },
                onQuit = { exitApplication() },
            )
        }
        LaunchedEffect(Unit) { app.platform.quit = ::exitApplication }
        LaunchedEffect(visible, state.isMinimized) { AppVisibility.visible = visible && !state.isMinimized }

        Window(
            onCloseRequest = { visible = false },
            state = state,
            visible = visible,
            title = DesktopPaths.APP,
            onPreviewKeyEvent = { event -> Keys.onWindowKey(event, c) },
        ) {
            LaunchedEffect(Unit) {
                System.getenv("CLAUDE_PERSIST_DRIVER")?.let { Driver(java.io.File(it), c, { window }, state).start() }
                window.minimumSize = Dimension(WindowMemory.MIN_WIDTH, WindowMemory.MIN_HEIGHT)
                if (paths.isMac) MacChrome.unifiedTitleBar(window)
                app.platform.desk.window = window
            }
            val theme = Palette.theme
            LaunchedEffect(theme) { if (paths.isMac) MacChrome.windowAppearance(window, theme) }
            AppMenus(c, onClose = { c.commands.tryEmit(AppCommand.CloseChat) }, onQuit = ::exitApplication, onUpdates = {
                // Settings shows how the check goes, and has the button.
                c.commands.tryEmit(AppCommand.Settings)
                app.updater.check()
            })
            PersistTheme {
                CompositionLocalProvider(LocalContainer provides c) {
                    Box(Modifier.fillMaxSize().background(Palette.page)) {
                        Root(c, onNothingToClose = { visible = false })
                        with(Toasts) { Host() }
                    }
                }
            }
            if (about) AboutWindow { about = false }
        }
    }
}

private fun screens(): List<Rectangle> = runCatching {
    GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration.bounds }
}.getOrDefault(emptyList())

/** File, Edit, View and Window, with the shortcuts a Mac app has. */
@Composable
private fun FrameWindowScope.AppMenus(c: Container, onClose: () -> Unit, onQuit: () -> Unit, onUpdates: () -> Unit) {
    val mac = DesktopPaths().isMac
    fun shortcut(key: Key, shift: Boolean = false, alt: Boolean = false) = KeyShortcut(key, meta = mac, ctrl = !mac, shift = shift, alt = alt)
    MenuBar {
        Menu("File") {
            Item("New Chat", shortcut = shortcut(Key.N), onClick = { c.commands.tryEmit(AppCommand.NewChat) })
            Item("Import a Session…", onClick = { c.commands.tryEmit(AppCommand.Import) })
            Separator()
            Item("Close", shortcut = shortcut(Key.W), onClick = onClose)
            Separator()
            Item("Sign In Again…", onClick = { c.commands.tryEmit(AppCommand.SignIn) })
            if (!mac) {
                Item("Settings", shortcut = shortcut(Key.Comma), onClick = { c.commands.tryEmit(AppCommand.Settings) })
                Separator()
                Item("Quit", shortcut = shortcut(Key.Q), onClick = onQuit)
            }
        }
        Menu("Edit") {
            Item("Undo", shortcut = shortcut(Key.Z), onClick = { EditKeys.send(window, Key.Z) })
            Item("Redo", shortcut = shortcut(Key.Z, shift = true), onClick = { EditKeys.send(window, Key.Z, shift = true) })
            Separator()
            Item("Cut", shortcut = shortcut(Key.X), onClick = { EditKeys.send(window, Key.X) })
            Item("Copy", shortcut = shortcut(Key.C), onClick = { EditKeys.send(window, Key.C) })
            Item("Paste", shortcut = shortcut(Key.V), onClick = { EditKeys.send(window, Key.V) })
            Item("Select All", shortcut = shortcut(Key.A), onClick = { EditKeys.send(window, Key.A) })
        }
        Menu("View") {
            Item("Show or Hide Sidebar", shortcut = shortcut(Key.B), onClick = { c.commands.tryEmit(AppCommand.ToggleSidebar) })
            Separator()
            // Cmd+1 to Cmd+9 are the tabs', as in a browser; these take Option too.
            Item("Feed", shortcut = shortcut(Key.One, alt = true), onClick = { c.commands.tryEmit(AppCommand.Feed) })
            Item("Files", shortcut = shortcut(Key.Two, alt = true), onClick = { c.commands.tryEmit(AppCommand.Files) })
            Item("Server", shortcut = shortcut(Key.Three, alt = true), onClick = { c.commands.tryEmit(AppCommand.Server) })
            Separator()
            for (choice in ThemeChoice.entries) {
                RadioButtonItem(choice.label, selected = Palette.theme == choice, onClick = {
                    Palette.theme = choice
                    c.settings.theme = choice.id
                })
            }
        }
        Menu("Chats") {
            Item("Search Chats", shortcut = shortcut(Key.K), onClick = { c.commands.tryEmit(AppCommand.Search) })
            Separator()
            Item("Next Chat", shortcut = shortcut(Key.RightBracket, shift = true), onClick = { c.commands.tryEmit(AppCommand.NextChat) })
            Item("Previous Chat", shortcut = shortcut(Key.LeftBracket, shift = true), onClick = { c.commands.tryEmit(AppCommand.PreviousChat) })
            Item("Reopen Closed Chat", shortcut = shortcut(Key.T, shift = true), onClick = { c.commands.tryEmit(AppCommand.ReopenChat) })
        }
        Menu("Window") {
            Item("Minimize", shortcut = shortcut(Key.M), onClick = { window.isMinimized = true })
            Item("Zoom", onClick = {
                MacDesk.zoom(window)
            })
        }
        // Java can't add to the Mac's own application menu, where this would sit.
        Menu("Help") {
            Item("Check for Updates…", onClick = onUpdates)
        }
    }
}

@Composable
private fun AboutWindow(onClose: () -> Unit) {
    DialogWindow(
        onCloseRequest = onClose,
        title = "About ${DesktopPaths.APP}",
        resizable = false,
        state = rememberDialogState(size = DpSize(340.dp, 220.dp)),
    ) {
        PersistTheme {
            Column(
                Modifier.fillMaxSize().background(Palette.page).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                Text(DesktopPaths.APP, style = Type.title.copy(fontWeight = FontWeight.SemiBold))
                Text("Version ${DesktopPlatform.appVersion()}", style = Type.small)
                Text("Your Claude Persist chats on your Mac.", style = Type.small)
            }
        }
    }
}

/** Keys the whole window answers: Escape and Cmd+[ go back. */
object Keys {
    private val mac by lazy { DesktopPaths().isMac }

    /** The tab Cmd+1 to Cmd+9 picks (Ctrl off a Mac); null for any other key. */
    fun tabKey(event: androidx.compose.ui.input.key.KeyEvent): AppCommand? {
        val command = if (mac) event.isMetaPressed && !event.isCtrlPressed else event.isCtrlPressed && !event.isMetaPressed
        if (!command || event.isShiftPressed || event.isAltPressed) return null
        return when (event.key) {
            Key.One -> AppCommand.Tab1
            Key.Two -> AppCommand.Tab2
            Key.Three -> AppCommand.Tab3
            Key.Four -> AppCommand.Tab4
            Key.Five -> AppCommand.Tab5
            Key.Six -> AppCommand.Tab6
            Key.Seven -> AppCommand.Tab7
            Key.Eight -> AppCommand.Tab8
            Key.Nine -> AppCommand.LastTab
            else -> null
        }
    }

    fun onWindowKey(event: androidx.compose.ui.input.key.KeyEvent, c: Container): Boolean {
        EditKeys.seen(event)
        if (event.type != KeyEventType.KeyDown) return false
        // Ctrl+Tab walks the tabs, as everywhere; a menu item can't have it.
        if (event.key == Key.Tab && event.isCtrlPressed) {
            c.commands.tryEmit(if (event.isShiftPressed) AppCommand.PreviousChat else AppCommand.NextChat)
            return true
        }
        // Cmd+1 to Cmd+9 pick a tab, as in a browser: nine menu items would only clutter the menu.
        tabKey(event)?.let {
            c.commands.tryEmit(it)
            return true
        }
        val back = event.key == Key.Escape || (event.key == Key.LeftBracket && !event.isShiftPressed && (event.isMetaPressed || event.isCtrlPressed))
        if (!back) return false
        if (BackDispatch.dispatch()) return true
        c.commands.tryEmit(AppCommand.Back)
        return event.key != Key.Escape
    }
}
