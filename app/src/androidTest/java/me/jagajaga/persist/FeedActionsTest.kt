package me.jagajaga.persist

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import me.jagajaga.persist.data.SessionInfo
import me.jagajaga.persist.platform.LocalContainer
import me.jagajaga.persist.ui.FeedComposer
import me.jagajaga.persist.ui.MainOnlyButton
import me.jagajaga.persist.ui.PersistTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FeedActionsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun selectedChatAndBroadcastHaveSeparateDraftsAndRecipients() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val store = ctx.container.store
        check(!ctx.container.settings.hasServer)
        val main = mutableStateOf(false)
        val first = SessionInfo("test-a", "Release review", "/", busy = true)
        val selected = mutableStateOf<SessionInfo?>(null)
        val before = store.outgoing.value.size
        compose.setContent {
            CompositionLocalProvider(LocalContainer provides ctx.container) {
                PersistTheme {
                    Column(Modifier.fillMaxSize().imePadding()) {
                        MainOnlyButton(main.value) { main.value = !main.value }
                        Spacer(Modifier.weight(1f))
                        FeedComposer(store, selected.value?.id, selected.value, listOf(first.id, "test-b")) { selected.value = null }
                    }
                }
            }
        }
        compose.onNodeWithText("Main only").performTouchInput { click() }
        compose.runOnIdle { check(main.value) }
        compose.onNodeWithText("All · 2").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextClearance()
        compose.onNode(hasSetTextAction()).performTextInput("Everyone")
        compose.runOnIdle { selected.value = first }
        compose.onNodeWithText("Everyone").assertDoesNotExist()
        compose.onNodeWithText(first.title).assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextInput("Private")
        compose.onNodeWithContentDescription("Send").performTouchInput { click() }
        compose.onNodeWithText("Clear").performTouchInput { click() }
        compose.onNodeWithText("Everyone").assertIsDisplayed()
        compose.onNodeWithContentDescription("Send").performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(listOf("test-a" to "Private", "test-a" to "Everyone", "test-b" to "Everyone"),
                store.outgoing.value.drop(before).map { it.sessionId to it.text })
        }
    }
}
