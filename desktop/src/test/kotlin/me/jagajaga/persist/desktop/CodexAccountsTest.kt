package me.jagajaga.persist.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.jagajaga.persist.Container
import me.jagajaga.persist.data.CodexAccountInfo
import me.jagajaga.persist.data.Store
import me.jagajaga.persist.net.GatewayClient
import me.jagajaga.persist.platform.LocalContainer
import me.jagajaga.persist.platform.Platform
import me.jagajaga.persist.ui.CodexAccountReserve
import me.jagajaga.persist.ui.PersistTheme
import me.jagajaga.persist.ui.chat.CodexSignInDialog
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Codex accounts in the app: the device-code sign-in (the code shown big,
 * Copy, Open page, done when the server's push says so, Cancel told to the
 * server), and the reserve row, the same one Claude's accounts have.
 */
class CodexAccountsTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** Every Codex op that reached the server, in order. */
    private val asked = LinkedBlockingQueue<JsonObject>()
    @Volatile private var socket: WebSocket? = null
    @Volatile private var accounts = """[$DEFAULT_IN]"""

    /** A tiny daemon: Codex's ops for real, an empty answer to everything else. */
    private fun daemon() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) { socket = webSocket }
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val req = Json.parseToJsonElement(text).jsonObject
                    val id = req["id"]!!.jsonPrimitive.int
                    val op = req["op"]!!.jsonPrimitive.content
                    if (op.contains("Codex") && op != "listCodexAccounts" && op != "codexStatus" && op != "listCodexModels") asked.add(req)
                    val result = when (op) {
                        "startCodexLogin" -> """{"loginId":"L1","url":"$URL","userCode":"$CODE"}"""
                        "listCodexAccounts" -> accounts
                        "codexStatus" -> """{"installed":true,"signedIn":true,"limits":[],"at":null}"""
                        "setCodexAccountReserve" -> {
                            val percent = req["percent"]!!.jsonPrimitive.int
                            accounts = """[${DEFAULT_IN.replace("\"reservePercent\":0", "\"reservePercent\":$percent")}]"""
                            accounts
                        }
                        else -> if (op.startsWith("list")) "[]" else "null"
                    }
                    webSocket.send("""{"kind":"response","id":$id,"ok":true,"result":$result}""")
                }
            })
        }
        server.start()
    }

    private fun store(): Store {
        daemon()
        val gw = GatewayClient(scope, wsUrl = { server.url("/proxy/7790/ws").toString().replaceFirst("http", "ws") }, cookie = { null })
        gw.start()
        return Store(gw, tmp.newFolder(), scope)
    }

    /** Pages "opened" and text "copied", kept here instead of reaching the Mac's browser and clipboard. */
    private val opened = CopyOnWriteArrayList<String>()
    @Volatile private var copied: AnnotatedString? = null
    private val clipboard = object : ClipboardManager {
        override fun getText() = copied
        override fun setText(annotatedString: AnnotatedString) { copied = annotatedString }
    }

    private fun container(): Container {
        val app = DesktopApp(DesktopPaths(home = tmp.newFolder(), os = "Linux", env = emptyMap()))
        val platform = object : Platform by app.platform {
            override fun openInBrowser(url: String) { opened += url }
        }
        return Container(app.settings, tmp.newFolder(), platform, cookie = { null })
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.shutdown()
    }

    private fun nextAsk(): JsonObject = asked.poll(10, TimeUnit.SECONDS) ?: throw AssertionError("nothing reached the server")

    /** The next op, the clock moving meanwhile: with it held, the dialog's own coroutines would never send it. */
    private fun nextAskTicking(): JsonObject {
        for (i in 0 until 400) {
            asked.poll(20, TimeUnit.MILLISECONDS)?.let { return it }
            rule.mainClock.advanceTimeBy(50)
        }
        throw AssertionError("nothing reached the server")
    }

    /** Lets the clock run, a frame at a time, until [done]: the spinner never lets the UI go idle by itself. */
    private fun advanceUntil(what: String, done: () -> Boolean) {
        for (i in 0 until 300) {
            if (done()) return
            rule.mainClock.advanceTimeBy(50)
            Thread.sleep(10)
        }
        throw AssertionError("never happened: $what")
    }

    private fun showSignIn(store: Store, account: String?, onDone: () -> Unit) {
        val c = container()
        // The spinner turns for as long as the sign-in waits: the clock is moved by hand.
        rule.mainClock.autoAdvance = false
        rule.setContent {
            PersistTheme {
                CompositionLocalProvider(LocalContainer provides c, LocalClipboardManager provides clipboard) {
                    CodexSignInDialog(store, onDone = onDone, account = account)
                }
            }
        }
        rule.mainClock.advanceTimeBy(100)
    }

    private fun exists(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `a new account's code shows big, copies, opens its page, and the push that signs it in closes the dialog`() {
        val store = store()
        var done = 0
        kotlinx.coroutines.runBlocking { store.refreshCodex() }
        assertEquals("the accounts as they are before the sign-in", 1, store.codexAccounts.value.size)
        showSignIn(store, account = null) { done++ }

        rule.onNodeWithText("New named account").performClick()
        rule.onNodeWithText("Name, e.g. work").performTextInput("work")
        rule.mainClock.advanceTimeBy(100)
        rule.onNodeWithText("Get a code").performClick()
        val start = nextAskTicking()
        assertEquals("startCodexLogin", start["op"]!!.jsonPrimitive.content)
        assertEquals("work", start["name"]!!.jsonPrimitive.content)

        advanceUntil("the code") { rule.onAllNodesWithText(CODE).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("codex-user-code").assertTextEquals(CODE)
        assertTrue("it says it is waiting", exists("Waiting for the sign-in"))
        assertTrue("the page is named", exists(URL))

        rule.onNodeWithText("Copy code").performClick()
        rule.mainClock.advanceTimeBy(100)
        assertEquals(CODE, copied?.text)
        assertTrue(exists("Copied"))

        rule.onNodeWithText("Open page").performClick()
        rule.mainClock.advanceTimeBy(100)
        assertEquals(listOf(URL), opened.toList())
        assertEquals("still waiting: nothing says it is signed in yet", 0, done)

        // The server signs it in and tells every client.
        accounts = """[$DEFAULT_IN,$WORK_IN]"""
        socket!!.send("""{"kind":"codexAccounts","accounts":$accounts}""")
        advanceUntil("the dialog closing") { done > 0 }
        assertEquals(1, done)
        assertNull("a sign-in that finished is not cancelled", asked.poll(500, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `a lapsed account asks for its code at once, and Cancel tells the server to stop waiting`() {
        val store = store()
        var done = 0
        showSignIn(store, account = "default") { done++ }
        val start = nextAskTicking()
        assertEquals("startCodexLogin", start["op"]!!.jsonPrimitive.content)
        assertNull("the default account goes without a name", start["name"])
        advanceUntil("the code") { rule.onAllNodesWithText(CODE).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(exists("Sign in to Codex"))

        rule.onNodeWithText("Cancel").performClick()
        val cancel = nextAskTicking()
        assertEquals("cancelCodexLogin", cancel["op"]!!.jsonPrimitive.content)
        assertEquals("L1", cancel["loginId"]!!.jsonPrimitive.content)
        assertEquals(1, done)
    }

    @Test
    fun `a Codex account's reserve is asked of the server for that account`() {
        val store = store()
        kotlinx.coroutines.runBlocking { store.refreshCodex() }
        rule.setContent {
            PersistTheme {
                val list by store.codexAccounts.collectAsState()
                CodexAccountReserve(store, list.firstOrNull() ?: CodexAccountInfo("default", null))
            }
        }
        rule.onNodeWithText("Keep in reserve").assertExists()
        rule.onNodeWithText("Off").assertIsSelected()
        rule.onNodeWithText("70%").performClick()
        val req = nextAsk()
        assertEquals("setCodexAccountReserve", req["op"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, req["configDir"])
        assertEquals(70, req["percent"]!!.jsonPrimitive.int)
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Stops using this account at 30% and moves chats to another.").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("70%").assertIsSelected()
        assertEquals(70, store.codexAccounts.value.single().reservePercent)
    }

    /**
     * Settings' Codex section and the code dialog, for a person to look at,
     * only when asked for: CODEX_SHOTS=<folder> CODEX_THEME=light|dark CODEX_WIDTH=<dp>.
     * Below 600 dp it is drawn as a phone draws it.
     */
    @Test
    fun shots() {
        val dir = System.getenv("CODEX_SHOTS") ?: return
        val theme = System.getenv("CODEX_THEME")?.let { me.jagajaga.persist.ui.ThemeChoice.of(it) } ?: me.jagajaga.persist.ui.ThemeChoice.Light
        val width = System.getenv("CODEX_WIDTH")?.toInt() ?: 1000
        val soon = System.currentTimeMillis() + 3 * 3_600_000
        accounts = """[${DEFAULT_IN.replace("\"lastUsage\":null", "\"lastUsage\":{\"at\":1,\"limits\":[{\"window\":\"five_hour\",\"label\":\"5 hour limit\",\"usedPercent\":42,\"resetsAt\":$soon},{\"window\":\"weekly\",\"label\":\"Weekly limit\",\"usedPercent\":100,\"resetsAt\":${soon + 86_400_000}}]}")},""" +
            """${WORK_IN.replace("\"signedIn\":true", "\"signedIn\":true,\"loginExpired\":true")}]"""
        daemon()
        val app = DesktopApp(DesktopPaths(home = tmp.root, os = "Linux", env = emptyMap()))
        app.settings.server = server.url("/").toString().trimEnd('/')
        app.container.startGateway()
        me.jagajaga.persist.ui.Palette.theme = theme
        if (width < 600) me.jagajaga.persist.ui.Form.desktop = false
        var dialog by androidx.compose.runtime.mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            PersistTheme {
                CompositionLocalProvider(LocalContainer provides app.container) {
                    // Settings' column as it is laid out there: capped, padded, on the page colour.
                    androidx.compose.foundation.layout.Box(
                        androidx.compose.ui.Modifier.size(width.dp, 560.dp).background(me.jagajaga.persist.ui.Palette.page),
                        contentAlignment = androidx.compose.ui.Alignment.TopCenter,
                    ) {
                        androidx.compose.foundation.layout.Column(
                            androidx.compose.ui.Modifier.widthIn(max = me.jagajaga.persist.ui.Layout.SETTINGS_MAX_WIDTH).fillMaxWidth().padding(16.dp),
                        ) { me.jagajaga.persist.ui.CodexSection(app.container) }
                    }
                    if (dialog) CodexSignInDialog(app.container.store, onDone = {}, account = "default")
                }
            }
        }
        advanceUntil("the Codex section") { exists("Add ChatGPT account") && exists("work@example.com") }
        rule.mainClock.advanceTimeBy(500)
        fun save(name: String, image: androidx.compose.ui.graphics.ImageBitmap) =
            javax.imageio.ImageIO.write(image.toAwtImage(), "png", java.io.File(dir, "codex-$name-${theme.id}-$width.png"))
        save("settings", rule.onRoot().captureToImage())
        dialog = true
        advanceUntil("the code") { rule.onAllNodesWithText(CODE).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(500)
        save("dialog", rule.onNode(androidx.compose.ui.test.isDialog()).captureToImage())
        me.jagajaga.persist.ui.Form.desktop = true
    }

    private companion object {
        const val URL = "https://auth.openai.com/codex/device"
        const val CODE = "ABCD-1234"
        const val DEFAULT_IN = """{"name":"default","configDir":null,"active":true,"signedIn":true,"email":"me@example.com","plan":"plus","reservePercent":0,"lastUsage":null}"""
        const val WORK_IN = """{"name":"work","configDir":"/home/u/.codex-accounts/work","active":false,"signedIn":true,"email":"work@example.com","plan":"pro","lastUsage":null}"""
    }
}
