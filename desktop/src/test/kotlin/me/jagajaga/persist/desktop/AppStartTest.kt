package me.jagajaga.persist.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import me.jagajaga.persist.platform.LocalContainer
import me.jagajaga.persist.ui.PersistTheme
import me.jagajaga.persist.ui.Root
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The app's first frame, with work already waiting for it. The screens sit
 * inside BoxWithConstraints, which composes them during layout, after the
 * effects around it have run: anything navigating then, before the graph is
 * set, throws and takes the whole window down.
 */
class AppStartTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private fun app(): DesktopApp {
        val app = DesktopApp(DesktopPaths(home = tmp.root, os = "Linux", env = emptyMap()))
        // Nothing listens here, so the app shows its screens with no connection.
        app.settings.server = "http://127.0.0.1:9"
        return app
    }

    /** What a real window provides and the test's bare scene does not. */
    private val owner = object : LifecycleOwner, ViewModelStoreOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val viewModelStore = ViewModelStore()
    }

    /** Show the app and let a second of frames pass; spinners never go idle, so the clock is driven by hand. */
    private fun show(app: DesktopApp, width: Int) {
        rule.mainClock.autoAdvance = false
        compose(app, width)
        rule.mainClock.advanceTimeBy(1_000)
    }

    /** Frames, until the chat's own header is up: the move to its screen takes a few. */
    private fun awaitChat() {
        repeat(100) {
            if (rule.onAllNodesWithText("Tasks").fetchSemanticsNodes().isNotEmpty()) return
            rule.mainClock.advanceTimeBy(100)
            Thread.sleep(10)
        }
    }

    private fun compose(app: DesktopApp, width: Int) = rule.setContent {
        PersistTheme {
            CompositionLocalProvider(
                LocalContainer provides app.container,
                LocalLifecycleOwner provides owner,
                LocalViewModelStoreOwner provides owner,
            ) {
                Box(Modifier.size(width.dp, 700.dp)) { Root(app.container) }
            }
        }
    }

    @Test
    fun `a chat asked for before the first frame opens on a narrow window`() {
        val app = app()
        app.container.pendingOpen.value = "chat-1"
        show(app, 600)
        awaitChat()
        assertNull("the chat was opened and the request cleared", app.container.pendingOpen.value)
        rule.onAllNodesWithText("Tasks").assertCountEquals(1)
        // No room for the sidebar beside it.
        rule.onAllNodesWithText("New chat").assertCountEquals(0)
    }

    @Test
    fun `a chat asked for before the first frame opens on a wide window`() {
        val app = app()
        app.container.pendingOpen.value = "chat-1"
        show(app, 1200)
        awaitChat()
        assertNull("the chat was opened and the request cleared", app.container.pendingOpen.value)
        // The sidebar is right there, so the chat has no arrow back to it.
        rule.onAllNodesWithText("New chat").assertCountEquals(1)
        rule.onAllNodesWithContentDescription("Back").assertCountEquals(0)
        rule.onAllNodesWithText("Tasks").assertCountEquals(1)
    }

    @Test
    fun `import and settings are in the menu bar, not the sidebar`() {
        val app = app()
        show(app, 1200)
        rule.onAllNodesWithText("New chat").assertCountEquals(1)
        rule.onAllNodesWithText("Import a session").assertCountEquals(0)
        rule.onAllNodesWithText("Settings").assertCountEquals(0)
        // File > Import a Session… still gets there.
        rule.runOnUiThread { app.container.commands.tryEmit(me.jagajaga.persist.AppCommand.Import) }
        repeat(50) {
            if (rule.onAllNodesWithText("Import a Claude Code session").fetchSemanticsNodes().isNotEmpty()) return
            rule.mainClock.advanceTimeBy(100)
            Thread.sleep(10)
        }
        rule.onAllNodesWithText("Import a Claude Code session").assertCountEquals(1)
    }
}
