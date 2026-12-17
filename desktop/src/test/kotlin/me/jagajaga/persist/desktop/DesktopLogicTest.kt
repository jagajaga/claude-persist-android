package me.jagajaga.persist.desktop

import androidx.compose.ui.input.key.Key
import me.jagajaga.persist.Settings
import me.jagajaga.persist.notify.NotifyRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Rectangle
import java.io.File
import java.nio.file.Files

class DesktopLogicTest {
    private val dir = Files.createTempDirectory("desktop").toFile()

    @Test
    fun `settings are kept in Application Support on a Mac, and survive a restart`() {
        val paths = DesktopPaths(home = File("/Users/ada"), os = "Mac OS X", env = emptyMap())
        assertEquals(File("/Users/ada/Library/Application Support/Claude Persist/settings.properties"), paths.settings)
        assertEquals(File("/Users/ada/Library/Caches/Claude Persist"), paths.cache)
        assertEquals(File("/home/ada/.config/claude-persist"), DesktopPaths(File("/home/ada"), "Linux", emptyMap()).support)

        val file = File(dir, "settings.properties")
        Settings(FilePrefs(file)).apply {
            server = "https://code.example.com/"
            gatewayPort = 7791
            notifyDone = true
            theme = "vs-dark"
        }
        val again = Settings(FilePrefs(file))
        assertEquals("https://code.example.com", again.server)
        assertEquals(7791, again.gatewayPort)
        assertTrue(again.notifyDone)
        assertFalse(again.notifyNeedsMe)
        assertEquals("vs-dark", again.theme)
        assertTrue(dir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test
    fun `the window reopens where it was, unless that is off every screen`() {
        val prefs = FilePrefs(File(dir, "w.properties"))
        val memory = WindowMemory(prefs)
        val screen = listOf(Rectangle(0, 0, 1440, 900))
        assertEquals(WindowMemory.Bounds(null, null, WindowMemory.DEFAULT_WIDTH, WindowMemory.DEFAULT_HEIGHT, false), memory.load(screen))
        memory.save(100, 80, 900, 700, maximized = false)
        assertEquals(WindowMemory.Bounds(100, 80, 900, 700, false), memory.load(screen))
        memory.save(5000, 80, 900, 700, maximized = false) // on a monitor since unplugged
        assertEquals(WindowMemory.Bounds(null, null, 900, 700, false), memory.load(screen))
        memory.save(0, 0, 100, 100, maximized = false) // never smaller than the window may be
        assertEquals(WindowMemory.MIN_WIDTH, memory.load(screen).width)
        memory.save(0, 0, 0, 0, maximized = true)
        assertTrue(memory.load(screen).maximized)
    }

    @Test
    fun `a notification's text can't break out of the AppleScript`() {
        val script = MacNotices.script("chat \"x\"", "said \\\" & do shell script \"rm\"\nnext", MacNotices.subtitle(NotifyRules.ATTENTION))
        assertEquals("""display notification "said \\\" & do shell script \"rm\" next" with title "chat \"x\"" subtitle "Needs you"""", script)
        val ran = mutableListOf<List<String>>()
        MacNotices { ran += it }.show(1, "s", NotifyRules.Notice(NotifyRules.DONE, "", "done"), tasks = false)
        assertEquals(listOf("osascript", "-e", """display notification "done" with title "Claude Persist" subtitle "Finished""""), ran.single())
    }

    @Test
    fun `a download never overwrites a file already in Downloads`() {
        assertEquals("report.pdf", Downloads.freeName(dir, "report.pdf").name)
        File(dir, "report.pdf").writeText("x")
        File(dir, "report (2).pdf").writeText("x")
        assertEquals("report (3).pdf", Downloads.freeName(dir, "report.pdf").name)
        assertEquals("a_b", Downloads.freeName(dir, "a/b").name)
    }

    @Test
    fun `pictures are halved until they fit, as on the phone`() {
        assertEquals(1, Images.sampleFor(800, 600, 1799))
        assertEquals(4, Images.sampleFor(4032, 3024, 1799))
        assertEquals(1, Images.sampleFor(4096, 10, 4096))
        assertEquals(2, Images.sampleFor(4097, 10, 4096))
    }

    @Test
    fun `an Edit menu item fired by its own key press does not press it again`() {
        val now = System.nanoTime()
        assertFalse(EditKeys.shouldSend(Key.V to now, Key.V, now + 50_000_000))
        assertTrue(EditKeys.shouldSend(Key.C to now, Key.V, now))
        assertTrue(EditKeys.shouldSend(Key.V to now - 2_000_000_000, Key.V, now))
        assertTrue(EditKeys.shouldSend(null, Key.V, now))
    }

    @Test
    fun `cookie header is null with no login`() = assertNull(CookieStore(null).header("https://code.example.com"))
}
