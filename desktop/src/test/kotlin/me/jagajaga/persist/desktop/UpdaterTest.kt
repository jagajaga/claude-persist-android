package me.jagajaga.persist.desktop

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds

/** Which build is offered, what is refused, and that a refusal leaves the installed app alone. */
class UpdaterTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun v(s: String) = MacVersion.of(s)!!

    private fun asset(name: String, size: Long = 10, state: String = "uploaded") =
        """{"name":"$name","size":$size,"state":"$state","browser_download_url":"https://github.com/x/$name"}"""

    private fun release(vararg assets: String, draft: Boolean = false, prerelease: Boolean = false) =
        """{"draft":$draft,"prerelease":$prerelease,"html_url":"https://github.com/r","assets":[${assets.joinToString(",")}]}"""

    @Test
    fun `versions compare as numbers`() {
        assertTrue(v("1.0.10") > v("1.0.9"))
        assertTrue(v("1.10.0") > v("1.9.9"))
        assertTrue(v("2.0.0") > v("1.99.99"))
        assertEquals(0, v("1.0.3").compareTo(v("1.0.3")))
        for (bad in listOf("dev", "1.0", "1.0.3-beta", "1.0.3.4", "", "99999999999.0.0")) assertNull(bad, MacVersion.of(bad))
    }

    @Test
    fun `the newest mac build is found behind the phone's releases, whatever their order`() {
        val list = listOf(
            release(asset("claude-persist-0.1.130.apk")),
            release(asset("claude-persist-0.1.125.apk"), asset("Claude-Persist-1.0.9.dmg")),
            release(asset("Claude-Persist-1.0.10.dmg", size = 77)),
            release(asset("Claude-Persist-1.0.2.dmg")),
        ).joinToString(",", "[", "]")
        assertEquals(MacRelease(v("1.0.10"), "https://github.com/x/Claude-Persist-1.0.10.dmg", 77, "https://github.com/r"), Releases.newest(list))
    }

    @Test
    fun `drafts, previews, half-uploaded and oddly named files are not offered`() {
        val list = listOf(
            release(asset("Claude-Persist-9.0.0.dmg"), draft = true),
            release(asset("Claude-Persist-8.0.0.dmg"), prerelease = true),
            release(asset("Claude-Persist-7.0.0.dmg", state = "starter"), asset("Claude-Persist-6.0.0.dmg", size = 0)),
            release(asset("Claude-Persist-5.0.0-beta.dmg"), asset("Claude-Persist-5.0.0.dmg.zip"), asset("Other-Claude-Persist-5.0.0.dmg")),
        ).joinToString(",", "[", "]")
        assertNull(Releases.newest(list))
        assertNull(Releases.newest("[]"))
        assertThrows(Exception::class.java) { Releases.newest("""{"message":"rate limit"}""") }
    }

    /** The Mac's tools, played: what is in the disk image and what codesign, spctl and plutil say of it. */
    private inner class Mac(
        val codesign: Int = 0,
        val spctl: Pair<Int, String> = 0 to "app: accepted\nsource=Notarized Developer ID\n",
        val inside: String = "1.0.4",
        val empty: Boolean = false,
    ) {
        val apps = tmp.newFolder("Applications" + tmp.root.list()!!.size)
        val installed = File(apps, "Claude Persist.app").apply { mkdirs(); File(this, "old").writeText("1.0.3") }
        val work = File(tmp.root, "work")
        val ran = mutableListOf<List<String>>()

        fun run(c: List<String>): MacInstall.Ran {
            ran += c
            return when (File(c[0]).name) {
                "hdiutil" -> {
                    if (c[1] == "attach") { if (!empty) File(c[c.indexOf("-mountpoint") + 1], "Claude Persist.app").mkdirs() }
                    else File(c[2], "Claude Persist.app").delete()
                    MacInstall.Ran(0, "")
                }
                "ditto" -> { File(c[2]).mkdirs(); MacInstall.Ran(0, "") }
                "codesign" -> MacInstall.Ran(codesign, "")
                "spctl" -> MacInstall.Ran(spctl.first, spctl.second)
                "plutil" -> MacInstall.Ran(0, inside + "\n")
                "rm" -> { File(c.last()).deleteRecursively(); MacInstall.Ran(0, "") }
                else -> error("unexpected $c")
            }
        }

        fun install(current: String = "1.0.3") = MacInstall(installed, v(current), work, ::run)

        fun refusal(current: String = "1.0.3", announced: String = "1.0.4"): String {
            val e = assertThrows(UpdateRefused::class.java) { install(current).prepare(File("x.dmg"), v(announced)) }
            assertEquals("only the installed app is left", listOf("Claude Persist.app"), apps.list()!!.toList())
            assertEquals("1.0.3", File(installed, "old").readText())
            assertEquals("no disk image left attached", ran.count { it.getOrNull(1) == "attach" }, ran.count { it.getOrNull(1) == "detach" })
            return e.message!!
        }
    }

    @Test
    fun `a good build is copied beside the app and checked there`() {
        val mac = Mac()
        val prepared = mac.install().prepare(File("x.dmg"), v("1.0.4"))
        assertEquals(mac.apps, prepared.app.parentFile.parentFile)
        for (tool in listOf("codesign", "spctl")) assertEquals(prepared.app.path, mac.ran.single { it[0].endsWith(tool) }.last())
        val signed = mac.ran.single { it[0].endsWith("codesign") }
        assertTrue("$signed", signed.any { "P7VZX463FJ" in it && "anchor apple generic" in it && "me.jagajaga.persist" in it })
        assertTrue(signed.containsAll(listOf("--deep", "--strict")))
    }

    @Test
    fun `a build that is not ours, not approved, or not what was announced is refused`() {
        assertTrue("signed by" in Mac(codesign = 3).refusal())
        assertTrue("approved" in Mac(spctl = 3 to "rejected\nsource=Unnotarized Developer ID").refusal())
        assertTrue("approved" in Mac(spctl = 0 to "accepted\nsource=Developer ID").refusal())
        assertTrue("not 1.0.5" in Mac().refusal(announced = "1.0.5"))
        assertTrue("unknown" in Mac(inside = "dev").refusal())
        assertTrue("isn't newer" in Mac().refusal(current = "1.0.4"))
        assertTrue("isn't newer" in Mac().refusal(current = "1.0.10"))
        assertTrue("no app" in Mac(empty = true).refusal())
    }

    @Test
    fun `an app that can't replace itself says why`() {
        assertNull(Mac().install().obstacle())
        assertNotNull(MacInstall(null, v("1.0.3"), tmp.root).obstacle())
        val translocated = File(tmp.root, "AppTranslocation/A-B/d/Claude Persist.app").apply { mkdirs() }
        assertTrue("Applications" in MacInstall(translocated, v("1.0.3"), tmp.root).obstacle()!!)
        val locked = tmp.newFolder("locked")
        val app = File(locked, "Claude Persist.app").apply { mkdirs() }
        locked.setWritable(false)
        try {
            assertTrue("can't change" in MacInstall(app, v("1.0.3"), tmp.root).obstacle()!!)
        } finally {
            locked.setWritable(true)
        }
        assertNull(MacInstall.running(null))
        val real = File(tmp.root, "A/Claude Persist.app/Contents/MacOS").apply { mkdirs() }
        assertEquals(File(tmp.root, "A/Claude Persist.app"), MacInstall.running(File(real, "Claude Persist").path))
    }

    /** The script itself, run by a real shell; what it opens is a stand-in that writes down its arguments. */
    private inner class Swap {
        val apps = tmp.newFolder("it's \"here\" \$HOME")
        val app = File(apps, "Claude Persist.app").apply { mkdirs(); File(this, "v").writeText("old") }
        val stage = File(apps, MacInstall.STAGE + "1").apply { mkdirs() }
        val fresh = File(stage, "Claude Persist.app").apply { mkdirs(); File(this, "v").writeText("new") }
        val work = tmp.newFolder("work")
        val opened = File(tmp.root, "opened")
        val opener = File(tmp.root, "open.sh").apply { writeText("#!/bin/sh\nprintf '%s\\n' \"\$@\" >> '${opened.path}'\n"); setExecutable(true) }
        val install = MacInstall(app, v("1.0.3"), work)
        val running: Process = ProcessBuilder("sleep", "60").start()

        fun start() = install.swapWhenClosed(MacInstall.Prepared(stage, fresh), v("1.0.4"), running.pid(), opener.path)
        fun version() = File(app, "v").readText()
    }

    @Test
    fun `the swap waits for the app to close, then replaces and opens it`() {
        val s = Swap()
        val helper = s.start()
        Thread.sleep(700)
        assertTrue(helper.isAlive)
        assertEquals("old", s.version())
        s.running.destroy()
        s.running.waitFor()
        assertEquals(0, helper.waitFor())
        assertEquals("new", s.version())
        assertEquals("nothing left over", listOf("Claude Persist.app"), s.apps.list()!!.toList())
        assertEquals(s.app.path, s.opened.readLines().last())
        assertEquals("1.0.4", s.install.lastResult()!!.getOrNull())
        assertNull("said once", s.install.lastResult())
    }

    @Test
    fun `a swap that can't finish keeps the old app, opens it and says so`() {
        val s = Swap()
        s.fresh.deleteRecursively()
        val helper = s.start()
        s.running.destroy()
        s.running.waitFor()
        assertEquals(1, helper.waitFor())
        assertEquals("old", s.version())
        assertEquals(listOf("Claude Persist.app"), s.apps.list()!!.toList())
        assertEquals(s.app.path, s.opened.readLines().last())
        assertTrue(s.install.lastResult()!!.exceptionOrNull() is UpdateRefused)
    }

    @Test
    fun `the old app is put back when the new one can't be moved in`() {
        val s = Swap()
        s.running.destroy()
        s.running.waitFor()
        // An mv that refuses the new app and moves everything else.
        val tools = tmp.newFolder("tools")
        File(tools, "mv").apply { writeText("#!/bin/sh\ncase \"\$1\" in *'${MacInstall.STAGE}'*) exit 1;; esac\nexec /bin/mv \"\$@\"\n"); setExecutable(true) }
        val script = File(s.work, "swap.sh").apply { writeText(MacInstall::class.java.getResource("/swap.sh")!!.readText()) }
        val result = File(s.work, "result")
        val code = ProcessBuilder("/bin/sh", script.path, "${s.running.pid()}", s.app.path, s.fresh.path, File(s.apps, ".old").path, s.stage.path, result.path, "1.0.4", s.opener.path)
            .apply { environment()["PATH"] = tools.path + ":" + environment()["PATH"] }.start().waitFor()
        assertEquals(1, code)
        assertEquals("old", s.version())
        assertEquals(listOf("Claude Persist.app"), s.apps.list()!!.toList())
        assertEquals(s.app.path, s.opened.readLines().last())
        assertTrue("old one was kept" in s.install.lastResult()!!.exceptionOrNull()!!.message!!)
    }

    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After
    fun stop() {
        scope.cancel()
        server.shutdown()
    }

    private fun updater(mac: Mac, current: String = "1.0.3", sent: Int = 10) = Updater(
        scope, mac.install(current), v(current), mac.work,
        fetch = { _, target, progress -> target.writeBytes(ByteArray(sent)); progress(sent.toLong(), sent.toLong()) },
        releases = server.url("/releases").toString(),
    )

    private fun offer(version: String) = MockResponse().setBody("[" + release(asset("Claude-Persist-$version.dmg")).replace("https://github.com/x", server.url("/x").toString()) + "]")

    private suspend inline fun <reified T : UpdateState> Updater.await(): T = withTimeout(10_000) { state.first { it is T } as T }

    @Test
    fun `a check by itself keeps quiet when it fails, one you ask for answers`() = runBlocking<Unit> {
        val updater = updater(Mac())
        server.enqueue(MockResponse().setResponseCode(403))
        updater.start(first = 1.milliseconds, every = 1.hours)
        server.takeRequest()
        Thread.sleep(300)
        assertEquals(UpdateState.Idle(), updater.state.value)
        server.enqueue(MockResponse().setResponseCode(403))
        updater.check()
        withTimeout(10_000) { updater.state.first { it is UpdateState.Idle && it.note?.startsWith("Couldn't check") == true } }
        server.enqueue(offer("1.0.3"))
        updater.check()
        withTimeout(10_000) { updater.state.first { it == UpdateState.Idle("You have the newest version") } }
        server.enqueue(offer("1.0.4"))
        updater.check()
        assertEquals(UpdateState.Available("1.0.4", 10), updater.await<UpdateState.Available>())
    }

    @Test
    fun `the list is still found after the repository is renamed`() = runBlocking<Unit> {
        val updater = updater(Mac())
        server.enqueue(MockResponse().setResponseCode(301).setHeader("Location", server.url("/repositories/1/releases")))
        server.enqueue(offer("1.0.4"))
        updater.check()
        assertEquals("1.0.4", updater.await<UpdateState.Available>().version)
        assertEquals("/releases", server.takeRequest().path)
        assertEquals("/repositories/1/releases", server.takeRequest().path)
    }

    @Test
    fun `a failed check by itself is tried again soon, a good one is not`() = runBlocking<Unit> {
        val updater = updater(Mac())
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(offer("1.0.4"))
        server.enqueue(offer("1.0.5"))
        updater.start(first = 1.milliseconds, every = 1.hours, again = 50.milliseconds)
        assertEquals("1.0.4", updater.await<UpdateState.Available>().version)
        Thread.sleep(400)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a download of the wrong size, or a refused build, never closes the app`() = runBlocking<Unit> {
        for ((mac, sent) in listOf(Mac() to 9, Mac() to 11, Mac(codesign = 3) to 10)) {
            val updater = updater(mac, sent = sent)
            server.enqueue(offer("1.0.4"))
            updater.check()
            updater.await<UpdateState.Available>()
            server.enqueue(MockResponse())
            val quit = CompletableDeferred<Unit>()
            updater.install { quit.complete(Unit) }
            val failed = updater.await<UpdateState.Failed>()
            assertEquals("1.0.4", failed.version)
            assertFalse(quit.isCompleted)
            assertEquals(listOf("Claude Persist.app"), mac.apps.list()!!.toList())
            assertFalse(File(mac.work, "swap.sh").exists())
            assertFalse(File(mac.work, "Claude-Persist-1.0.4.dmg").exists())
        }
    }
}
