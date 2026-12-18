package me.jagajaga.persist.desktop

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import me.jagajaga.persist.data.Store
import me.jagajaga.persist.net.ConnectionState
import me.jagajaga.persist.ui.ConnectionBanner
import me.jagajaga.persist.ui.PersistTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** A message held back because the sign-in has gone says so, and offers the sign-in, not another try. */
class SendBannerTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun `a send turned away for a sign-in offers to sign in`() {
        var logins = 0
        var sends = 0
        // The banner's clock ticks every second: it never goes idle by itself.
        rule.mainClock.autoAdvance = false
        rule.setContent {
            PersistTheme {
                ConnectionBanner(
                    state = ConnectionState.Online,
                    queued = 1,
                    onLogin = { logins++ },
                    onRetry = {},
                    sending = Store.SendStatus(lastTryAt = 1, lastError = "Log in again to open this", signedOut = true),
                    onSendNow = { sends++ },
                )
            }
        }
        rule.mainClock.advanceTimeBy(500)
        rule.onAllNodesWithText("Signed out · 1 waiting to send. Sign in again to send it.").fetchSemanticsNodes().let { assertEquals(1, it.size) }
        rule.onAllNodesWithText("Log in again to open this", substring = true).fetchSemanticsNodes().let { assertEquals(0, it.size) }
        rule.onNodeWithText("Sign in").performClick()
        rule.mainClock.advanceTimeBy(100)
        assertEquals(1, logins)
        assertEquals(0, sends)
    }
}
