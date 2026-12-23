package me.jagajaga.persist

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import me.jagajaga.persist.data.SessionInfo
import me.jagajaga.persist.platform.LocalContainer
import me.jagajaga.persist.ui.ChatListScreen
import me.jagajaga.persist.ui.PersistTheme
import org.junit.Rule
import org.junit.Test

class EngineBadgeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun longTitlesLeaveRoomForEveryEngineBadge() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val labels = listOf("Claude", "Codex", "Gemini")
        val sessions = labels.mapIndexed { index, label ->
            SessionInfo("chat-$index", "Release $index review and deployment checklist for the next update", "/", engine = label.lowercase())
        }
        compose.setContent {
            CompositionLocalProvider(LocalContainer provides ctx.container) {
                PersistTheme { ChatListScreen(sessions, onOpen = {}, onNew = {}) }
            }
        }
        labels.forEach { compose.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed() }
    }
}
