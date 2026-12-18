package me.jagajaga.persist.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import me.jagajaga.persist.AppCommand
import me.jagajaga.persist.data.SessionInfo
import me.jagajaga.persist.platform.LocalContainer
import me.jagajaga.persist.ui.PersistTheme
import me.jagajaga.persist.ui.Root
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.abs

/**
 * The chat tabs behave as Firefox's do: the same width, shrinking to a
 * floor and then scrolling; picked as the button goes down and dragged to
 * move; the middle button closes; closing with the mouse keeps the widths
 * until the pointer leaves; Cmd+Shift+T reopens; Cmd+1..9 picks.
 */
@OptIn(ExperimentalTestApi::class)
class TabStripTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private val owner = object : LifecycleOwner, ViewModelStoreOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val viewModelStore = ViewModelStore()
    }

    /** An app with [count] chats open as tabs, the first in view. */
    private fun app(count: Int, width: Int): DesktopApp {
        val paths = DesktopPaths(home = tmp.root, os = "Linux", env = emptyMap())
        val ids = (1..count).map { "c$it" }
        val json = Json { encodeDefaults = true }
        File(paths.data, "x").parentFile.mkdirs()
        File(paths.data, "sessions.json").writeText(
            json.encodeToString(ListSerializer(SessionInfo.serializer()), ids.mapIndexed { i, id -> SessionInfo(id = id, title = "Chat ${i + 1}", cwd = "/w", lastActivityAt = 1000L - i) }),
        )
        File(paths.data, "tabs.json").writeText(json.encodeToString(ListSerializer(String.serializer()), ids))
        val app = DesktopApp(paths)
        app.settings.server = "http://127.0.0.1:9"
        assertEquals("the chats were read from the cache", count, app.container.store.sessions.value.size)
        app.container.pendingOpen.value = "c1"
        rule.mainClock.autoAdvance = false
        rule.setContent {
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
        frames(1_000)
        repeat(100) {
            if (tabs().size == count) return app
            frames(100)
            Thread.sleep(10)
        }
        assertEquals("all the tabs are up", count, tabs().size)
        return app
    }

    private fun frames(ms: Long) {
        rule.mainClock.advanceTimeBy(ms)
    }

    private fun tabs(): List<SemanticsNode> = rule.onAllNodesWithTag("tab").fetchSemanticsNodes()

    /** Each tab's own width, scrolled out of sight or not. */
    private fun widthsDp(): List<Float> = tabs().map { with(rule.density) { it.size.width.toDp().value } }

    private fun selected(): Int = tabs().indexOfFirst { it.config.getOrNull(SemanticsProperties.Selected) == true }

    private fun assertSame(widths: List<Float>) {
        assertTrue("all tabs are one width: $widths", widths.all { abs(it - widths.first()) < 0.6f })
    }

    @Test
    fun `few tabs are as wide as a tab gets`() {
        app(3, 1000)
        val widths = widthsDp()
        assertSame(widths)
        assertEquals(225f, widths.first(), 0.6f)
        // Wide enough for every tab's x.
        assertEquals(3, rule.onAllNodesWithContentDescription("Close tab").fetchSemanticsNodes().size)
    }

    @Test
    fun `many tabs shrink to the floor, then the strip scrolls`() {
        app(16, 1000)
        val widths = widthsDp()
        assertSame(widths)
        assertEquals(76f, widths.first(), 0.6f)
        val window = with(rule.density) { 1000.dp.toPx() }
        val last = tabs().last().let { it.positionInRoot.x + it.size.width }
        assertTrue("the last tab is past the window's edge, to scroll to: $last", last > window)
        // and the + stays in the window, after the strip.
        val plus = rule.onAllNodesWithTag("new-tab").fetchSemanticsNodes().single().boundsInRoot
        assertTrue("the + is in sight: $plus", plus.right <= window && plus.width > 0)
        // The tab in view is in sight, not scrolled away on the first frame.
        assertTrue("the first tab is in sight", tabs().first().positionInRoot.x >= 0f && tabs().first().boundsInRoot.width > 70f)
        // Too narrow for an x on each: only the tab in view has one.
        assertEquals(1, rule.onAllNodesWithContentDescription("Close tab").fetchSemanticsNodes().size)
    }

    @Test
    fun `tabs between the two widths share the room evenly`() {
        app(6, 1000)
        val widths = widthsDp()
        assertSame(widths)
        assertTrue("narrower than the widest, wider than the narrowest: $widths", widths.first() in 77f..224f)
    }

    @Test
    fun `the middle button closes a tab`() {
        val app = app(4, 1000)
        rule.onAllNodesWithTag("tab")[2].performMouseInput {
            moveTo(center)
            press(MouseButton.Tertiary)
            release(MouseButton.Tertiary)
        }
        frames(200)
        assertEquals(listOf("c1", "c2", "c4"), app.container.store.tabs.value)
        assertEquals("the tab in view stays in view", 0, selected())
    }

    @Test
    fun `a tab is picked as the button goes down`() {
        val app = app(4, 1000)
        rule.onAllNodesWithTag("tab")[2].performMouseInput {
            moveTo(center)
            press()
        }
        frames(200)
        assertEquals(2, selected())
        rule.onAllNodesWithTag("tab")[2].performMouseInput { release() }
        assertEquals(4, app.container.store.tabs.value.size)
    }

    @Test
    fun `dragging a tab moves it`() {
        val app = app(4, 1000)
        val step = with(rule.density) { (225.dp + 2.dp).toPx() }
        rule.onAllNodesWithTag("tab")[0].performMouseInput {
            moveTo(center)
            press()
            repeat(10) { moveBy(Offset(step * 1.6f / 10, 0f)) }
            release()
        }
        frames(200)
        assertEquals(listOf("c2", "c3", "c1", "c4"), app.container.store.tabs.value)
        assertEquals("the dragged tab is in view", 2, selected())
        assertSame(widthsDp())
    }

    @Test
    fun `a tab not in view can be dragged too`() {
        val app = app(4, 1000)
        val step = with(rule.density) { (tabs()[0].size.width + 2.dp.toPx()) }
        rule.onAllNodesWithTag("tab")[3].performMouseInput {
            moveTo(center)
            press()
            repeat(10) { moveBy(Offset(-step * 1.8f / 10, 0f)) }
            release()
        }
        frames(200)
        assertEquals(listOf("c1", "c4", "c2", "c3"), app.container.store.tabs.value)
        assertEquals("the dragged tab is in view", 1, selected())
    }

    @Test
    fun `closing with the mouse keeps the widths until the pointer leaves`() {
        app(6, 1000)
        val before = widthsDp().first()
        val x = rule.onAllNodesWithContentDescription("Close tab")
        x[0].performMouseInput { click() }
        frames(200)
        assertEquals(5, tabs().size)
        assertEquals("the tabs did not grow under the pointer", before, widthsDp().first(), 0.6f)
        rule.onAllNodesWithTag("tab")[0].performMouseInput { moveTo(Offset(10f, 200f)) }
        frames(200)
        assertTrue("with the pointer gone they share the room again", widthsDp().first() > before + 1f)
    }

    @Test
    fun `closing another tab with its x leaves you on the tab you were on`() {
        val app = app(4, 1000)
        assertEquals(0, selected())
        // Wide enough for an x on every tab: the third one's.
        val xs = rule.onAllNodesWithContentDescription("Close tab")
        assertEquals(4, xs.fetchSemanticsNodes().size)
        xs[2].performMouseInput { click() }
        frames(200)
        assertEquals(listOf("c1", "c2", "c4"), app.container.store.tabs.value)
        assertEquals("still on the first chat", 0, selected())
        // And the x of the tab in view closes it and shows its neighbour.
        rule.onAllNodesWithContentDescription("Close tab")[0].performMouseInput { click() }
        frames(200)
        assertEquals(listOf("c2", "c4"), app.container.store.tabs.value)
        assertEquals("its right-hand neighbour is in view", 0, selected())
    }

    @Test
    fun `closing tabs one after another never brings one back`() {
        val app = app(5, 1000)
        repeat(3) {
            rule.onAllNodesWithContentDescription("Close tab")[1].performMouseInput { click() }
            frames(50)
        }
        assertEquals(listOf("c1", "c5"), app.container.store.tabs.value)
        assertEquals(2, tabs().size)
    }

    @Test
    fun `the last tab closed comes back where it was`() {
        val app = app(4, 1000)
        rule.onAllNodesWithTag("tab")[1].performMouseInput {
            moveTo(center)
            press(MouseButton.Tertiary)
            release(MouseButton.Tertiary)
        }
        frames(200)
        assertEquals(listOf("c1", "c3", "c4"), app.container.store.tabs.value)
        rule.runOnUiThread { app.container.commands.tryEmit(AppCommand.ReopenChat) }
        frames(300)
        assertEquals(listOf("c1", "c2", "c3", "c4"), app.container.store.tabs.value)
        assertEquals("and is in view", 1, selected())
    }

    @Test
    fun `cmd and a number pick that tab, nine the last`() {
        val app = app(5, 1000)
        rule.runOnUiThread { app.container.commands.tryEmit(AppCommand.Tab3) }
        frames(200)
        assertEquals(2, selected())
        rule.runOnUiThread { app.container.commands.tryEmit(AppCommand.LastTab) }
        frames(200)
        assertEquals(4, selected())
        // No eighth tab: nothing changes.
        rule.runOnUiThread { app.container.commands.tryEmit(AppCommand.Tab8) }
        frames(200)
        assertEquals(4, selected())
    }

    @Test
    fun `the plus opens a new chat`() {
        app(2, 1000)
        // Navigation must happen on the window's thread, as a real click's does.
        val node = rule.onAllNodesWithTag("new-tab").fetchSemanticsNodes().single()
        rule.runOnUiThread { node.config[SemanticsActions.OnClick].action!!.invoke() }
        repeat(50) {
            if (tabs().isEmpty()) return
            frames(100)
            Thread.sleep(10)
        }
        assertTrue("the new chat screen is up in place of the tabs", tabs().isEmpty())
    }

    /** Pictures of the strip for a person to look at, only when asked for: TAB_SHOTS=<folder>. */
    @Test
    fun shots() {
        val dir = System.getenv("TAB_SHOTS") ?: return
        val theme = System.getenv("TAB_THEME")?.let { me.jagajaga.persist.ui.ThemeChoice.of(it) } ?: me.jagajaga.persist.ui.ThemeChoice.Light
        val count = System.getenv("TAB_COUNT")?.toInt() ?: 4
        val width = System.getenv("TAB_WIDTH")?.toInt() ?: 1000
        me.jagajaga.persist.ui.Palette.theme = theme
        app(count, width)
        rule.onAllNodesWithTag("tab")[1].performMouseInput { moveTo(center) }
        frames(300)
        val image = rule.onRoot().captureToImage().toAwtImage()
        javax.imageio.ImageIO.write(image, "png", File(dir, "tabs-${theme.id}-$count-$width.png"))
    }
}

