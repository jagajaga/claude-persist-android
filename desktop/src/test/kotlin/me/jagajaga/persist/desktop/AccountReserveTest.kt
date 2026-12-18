package me.jagajaga.persist.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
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
import me.jagajaga.persist.AppCommand
import me.jagajaga.persist.data.AccountInfo
import me.jagajaga.persist.data.Store
import me.jagajaga.persist.net.GatewayClient
import me.jagajaga.persist.platform.LocalContainer
import me.jagajaga.persist.ui.AccountReserve
import me.jagajaga.persist.ui.PersistTheme
import me.jagajaga.persist.ui.Root
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Each Claude account's "Keep in reserve" in Settings: it shows what the
 * server holds, and a tap asks the server for the new share, for that account.
 */
class AccountReserveTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val asked = LinkedBlockingQueue<JsonObject>()

    /** The server's accounts; setAccountReserve changes them as the daemon does. */
    @Volatile private var reserves = mapOf<String?, Int>(null to 0, WORK to 20)

    private fun accountsJson(): String =
        """[{"name":"default","configDir":null,"active":true,"email":"me@example.com","reservePercent":${reserves[null]},""" +
            """"lastUsage":{"at":1,"windows":{"five_hour":{"utilization":34},"seven_day":{"utilization":61}}}},""" +
            """{"name":"work","configDir":"$WORK","email":"work@example.com","reservePercent":${reserves[WORK]},""" +
            """"lastUsage":{"at":1,"windows":{"five_hour":{"utilization":12},"seven_day":{"utilization":88}}}}]"""

    /** A tiny daemon: accounts and the reserve for real, an empty answer to everything else; 50% it refuses. */
    private fun daemon() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {}
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val req = Json.parseToJsonElement(text).jsonObject
                    val id = req["id"]!!.jsonPrimitive.int
                    val op = req["op"]!!.jsonPrimitive.content
                    val result = when {
                        op == "setAccountReserve" -> {
                            asked.add(req)
                            val percent = req["percent"]!!.jsonPrimitive.int
                            if (percent == 50) {
                                webSocket.send("""{"kind":"response","id":$id,"ok":false,"error":"unknown op"}""")
                                return
                            }
                            val dir = req["configDir"]!!.let { if (it is JsonNull) null else it.jsonPrimitive.content }
                            reserves = reserves + (dir to percent)
                            accountsJson()
                        }
                        op == "listAccounts" -> accountsJson()
                        op.startsWith("list") -> "[]"
                        else -> "null"
                    }
                    webSocket.send("""{"kind":"response","id":$id,"ok":true,"result":$result}""")
                }
            })
        }
        server.start()
    }

    private fun store(work: Int = 20): Store {
        reserves = mapOf(null to 0, WORK to work)
        daemon()
        val gw = GatewayClient(scope, wsUrl = { server.url("/proxy/7790/ws").toString().replaceFirst("http", "ws") }, cookie = { null })
        gw.start()
        return Store(gw, tmp.newFolder(), scope)
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.shutdown()
    }

    /** The row for one account, fed from the store as Settings is. */
    private fun show(store: Store, configDir: String?, initial: AccountInfo) {
        rule.setContent {
            PersistTheme {
                val accounts by store.accounts.collectAsState()
                AccountReserve(store, accounts.firstOrNull { it.configDir == configDir } ?: initial)
            }
        }
    }

    private fun nextAsk(): JsonObject = asked.poll(10, TimeUnit.SECONDS) ?: throw AssertionError("no setAccountReserve reached the server")

    @Test
    fun `it shows the share the server holds`() {
        show(store(50), WORK, AccountInfo("work", WORK, reservePercent = 50))
        rule.onNodeWithText("Keep in reserve").assertExists()
        rule.onNodeWithText("50%").assertIsSelected()
        for (other in listOf("Off", "70%", "Custom")) rule.onNodeWithText(other).assertIsNotSelected()
        rule.onNodeWithText("Stops using this account at 50% and moves chats to another.").assertExists()
        assertEquals("no number box for a preset", 0, rule.onAllNodesWithTag("reserve-custom").fetchSemanticsNodes().size)
    }

    @Test
    fun `a tap asks the server to keep that share of that account`() {
        show(store(0), WORK, AccountInfo("work", WORK, reservePercent = 0))
        rule.onNodeWithText("70%").performClick()
        val req = nextAsk()
        assertEquals("setAccountReserve", req["op"]!!.jsonPrimitive.content)
        assertEquals(WORK, req["configDir"]!!.jsonPrimitive.content)
        assertEquals(70, req["percent"]!!.jsonPrimitive.int)
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Stops using this account at 30% and moves chats to another.").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("70%").assertIsSelected()
        rule.onNodeWithText("Off").assertIsNotSelected()
    }

    @Test
    fun `custom takes any number from 1 to 90`() {
        show(store(0), WORK, AccountInfo("work", WORK, reservePercent = 0))
        rule.onNodeWithText("Custom").performClick()
        rule.onNodeWithText("Custom").assertIsSelected()
        rule.onNodeWithTag("reserve-custom").performTextInput("35")
        rule.onNodeWithText("Save").performClick()
        val req = nextAsk()
        assertEquals(35, req["percent"]!!.jsonPrimitive.int)
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Stops using this account at 65% and moves chats to another.").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Custom").assertIsSelected()
    }

    @Test
    fun `a share of no preset shows as custom with its number`() {
        show(store(35), WORK, AccountInfo("work", WORK, reservePercent = 35))
        rule.onNodeWithText("Custom").assertIsSelected()
        rule.onNodeWithTag("reserve-custom").assertTextContains("35")
    }

    @Test
    fun `the default account is asked for by a null folder`() {
        show(store(), null, AccountInfo("default", null, reservePercent = 0))
        rule.onNodeWithText("Off: this account is used up to its limit.").assertExists()
        rule.onNodeWithText("70%").performClick()
        val req = nextAsk()
        assertEquals(JsonNull, req["configDir"])
        assertEquals(70, req["percent"]!!.jsonPrimitive.int)
    }

    @Test
    fun `a refusal puts the old share back and says so`() {
        show(store(70), WORK, AccountInfo("work", WORK, reservePercent = 70))
        rule.onNodeWithText("50%").performClick()
        nextAsk()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Not saved: unknown op", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("70%").assertIsSelected()
        rule.onNodeWithText("50%").assertIsNotSelected()
    }

    /**
     * The real Settings page with two accounts, for a person to look at, only
     * when asked for: RESERVE_SHOTS=<folder> RESERVE_THEME=light|dark RESERVE_WIDTH=<dp>.
     * Below 600 dp it is drawn as a phone draws it.
     */
    @Test
    fun shots() {
        val dir = System.getenv("RESERVE_SHOTS") ?: return
        val theme = System.getenv("RESERVE_THEME")?.let { me.jagajaga.persist.ui.ThemeChoice.of(it) } ?: me.jagajaga.persist.ui.ThemeChoice.Light
        val width = System.getenv("RESERVE_WIDTH")?.toInt() ?: 1000
        daemon()
        val app = DesktopApp(DesktopPaths(home = tmp.root, os = "Linux", env = emptyMap()))
        app.settings.server = server.url("/").toString().trimEnd('/')
        app.container.startGateway()
        me.jagajaga.persist.ui.Palette.theme = theme
        if (width < 600) me.jagajaga.persist.ui.Form.desktop = false
        val owner = object : LifecycleOwner, ViewModelStoreOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
            override val viewModelStore = ViewModelStore()
        }
        rule.mainClock.autoAdvance = false
        rule.setContent {
            PersistTheme {
                CompositionLocalProvider(
                    LocalContainer provides app.container,
                    LocalLifecycleOwner provides owner,
                    LocalViewModelStoreOwner provides owner,
                ) { Box(Modifier.size(width.dp, 768.dp)) { Root(app.container) } }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.runOnUiThread { app.container.commands.tryEmit(AppCommand.Settings) }
        for (i in 0 until 200) {
            if (rule.onAllNodesWithText("Keep in reserve").fetchSemanticsNodes().size == 2) break
            rule.mainClock.advanceTimeBy(100)
            Thread.sleep(20)
        }
        // The accounts are below the server's fields: scrolled up into view, as a person would.
        rule.onNodeWithText("Signing in again", substring = true).performScrollTo()
        rule.mainClock.advanceTimeBy(500)
        val image = rule.onRoot().captureToImage().toAwtImage()
        javax.imageio.ImageIO.write(image, "png", File(dir, "reserve-${theme.id}-$width.png"))
        assertEquals("both accounts are up", 2, rule.onAllNodesWithText("Keep in reserve").fetchSemanticsNodes().size)
        me.jagajaga.persist.ui.Form.desktop = true
    }

    private companion object {
        const val WORK = "/home/u/.claude-accounts/work"
    }
}
