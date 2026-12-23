package me.jagajaga.persist

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import me.jagajaga.persist.data.SessionInfo
import me.jagajaga.persist.platform.LocalContainer
import me.jagajaga.persist.ui.BroadcastDialog
import me.jagajaga.persist.ui.FeedActions
import me.jagajaga.persist.ui.PersistTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FeedActionsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun filterAndMessageOnlyTheChatsStillRunning() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val main = mutableStateOf(false)
        val show = mutableStateOf(false)
        val first = SessionInfo("a", "Release review", "/", busy = true)
        val second = first.copy(id = "b", title = "Build Android")
        val chats = mutableStateOf(listOf(first, second))
        val sent = mutableListOf<Pair<String, String>>()
        compose.setContent {
            CompositionLocalProvider(LocalContainer provides ctx.container) {
                PersistTheme {
                    FeedActions(main.value, { main.value = !main.value }, chats.value.size) { show.value = true }
                    if (show.value) BroadcastDialog(chats.value, { show.value = false }) { id, text -> sent += id to text }
                }
            }
        }
        compose.onNodeWithText("Main only").performTouchInput { click() }
        compose.runOnIdle { check(main.value) }
        compose.onNodeWithText("Message all (2)").performTouchInput { click() }
        compose.onNodeWithText("Send to 2").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("Status?")
        compose.runOnIdle { chats.value = listOf(first, second.copy(id = "c", title = "New chat")) }
        compose.onNodeWithText("New chat").assertDoesNotExist()
        compose.onNodeWithText("Send to 1").performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf("a" to "Status?"), sent) }
    }
}
