package me.jagajaga.persist.ui

import me.jagajaga.persist.data.*
import org.junit.Assert.*
import org.junit.Test

class ChatMetersTest {
    private val chat = SessionInfo("a", "chat", "/", account = "other", accountDir = "/other")
    private val global = UsageSnapshot(mapOf("seven_day" to RateWindow(39.0)))

    @Test fun changingChatsNeverShowsAnotherAccountsWindow() {
        val claude = AccountInfo("other", "/other", lastUsage = AccountUsage(mapOf("seven_day" to RateWindow(17.0))))
        val codex = CodexAccountInfo("default", active = true, lastUsage = CodexAccountUsage(listOf(CodexLimit("weekly", usedPercent = 62.0))))
        fun limit(s: SessionInfo) = chatLimit(s, listOf(claude), listOf(codex), emptyList(), global)
        assertEquals("7d" to 17.0, limit(chat))
        assertEquals("7d" to 62.0, limit(chat.copy(engine = "codex", codexAccount = "default")))
        assertNull(limit(chat.copy(engine = "codex", codexAccount = "missing")))
        assertNull(limit(chat.copy(engine = "gemini")))
    }

    @Test fun onlyOutsideChatUsesTheServerTotal() {
        val flow = TokenFlow(lastMinute = TokenCounts(processed = 9000), minuteBySession = mapOf("a" to 2000, "b" to 7000))
        assertEquals(2000L, flow.rateFor("a"))
        assertEquals(7000L, flow.rateFor("b"))
        assertEquals(0L, flow.rateFor("idle"))
        assertEquals(9000L, flow.rateFor(null))
        assertNull(flow.copy(minuteBySession = null).rateFor("a"))
    }
}
