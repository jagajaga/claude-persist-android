package me.jagajaga.persist.ui.chat

import kotlinx.serialization.json.Json
import me.jagajaga.persist.data.EngineModel
import me.jagajaga.persist.data.GeminiQuota
import me.jagajaga.persist.data.GeminiStatus
import me.jagajaga.persist.data.ModelDescriptor
import me.jagajaga.persist.data.SessionInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnginesTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private fun chat(engine: String?) = SessionInfo("s", "t", "/srv/demo", engine = engine, model = null)
    private val signedIn = GeminiStatus(installed = true, signedIn = true, email = "someone@example.com")
    private val signedOut = GeminiStatus(installed = true, signedIn = false)
    private val utc = java.time.ZoneId.of("UTC")
    private val now = java.time.Instant.parse("2026-11-25T17:30:00Z").toEpochMilli()

    @Test
    fun `a chat from an older server, with no engine, is Claude and carries no marker`() {
        val old = json.decodeFromString(SessionInfo.serializer(), """{"id":"a","title":"t","cwd":"/x"}""")
        assertNull(old.engine)
        assertFalse(Engines.isGemini(old))
        assertNull(Engines.tag(old))
        val gem = json.decodeFromString(SessionInfo.serializer(), """{"id":"a","title":"t","cwd":"/x","engine":"gemini"}""")
        assertEquals("Gemini", Engines.tag(gem))
    }

    @Test
    fun `a new chat is offered Gemini only once Antigravity is signed in`() {
        assertTrue(Engines.offerGemini(signedIn))
        assertFalse(Engines.offerGemini(signedOut))
        assertFalse("a server without Gemini", Engines.offerGemini(null))
    }

    @Test
    fun `a Gemini chat hides the Claude account, always shows the way back, and shows effort per model`() {
        val models = listOf(
            EngineModel("gemini-4-neon", "Gemini 4 Neon", listOf("low", "medium", "high", "xhigh")),
            EngineModel("gemini-4-carbon", "Gemini 4 Carbon", listOf("low", "medium", "high")),
            EngineModel("gemini-pro-orchestrator", "Orchestrator (Carbon)", emptyList()),
        )
        // Default model inherits Neon's thinking levels.
        assertEquals(Engines.Sections(engine = true, effort = true, account = false), Engines.sections(chat("gemini"), signedIn, models))
        assertEquals(listOf("", "low", "medium", "high", "xhigh"), Engines.geminiEffortChoices(chat("gemini"), models))
        // Carbon stops at high.
        assertEquals(listOf("", "low", "medium", "high"), Engines.geminiEffortChoices(chat("gemini").copy(model = "gemini-4-carbon"), models))
        // Orchestrators manage thinking themselves: no Effort section.
        val orch = chat("gemini").copy(model = "gemini-pro-orchestrator")
        assertEquals(Engines.Sections(engine = true, effort = false, account = false), Engines.sections(orch, signedIn, models))
        assertEquals(emptyList<String>(), Engines.geminiEffortChoices(orch, models))
        // Older servers send flat models without effortLevels: Effort stays hidden.
        val legacy = listOf(EngineModel("gemini-4-neon-high", "Gemini 4 Neon (High)"))
        assertEquals(Engines.Sections(engine = true, effort = false, account = false), Engines.sections(chat("gemini"), signedIn, legacy))
        // Signed out since: the engine choice stays, to move the chat back to Claude.
        assertEquals(Engines.Sections(engine = true, effort = false, account = false), Engines.sections(chat("gemini"), signedOut))
    }

    @Test
    fun `a Claude chat shows the engine choice only where Gemini can be picked`() {
        assertEquals(Engines.Sections(engine = true, effort = true, account = true), Engines.sections(chat("claude"), signedIn))
        assertEquals(Engines.Sections(engine = false, effort = true, account = true), Engines.sections(chat(null), signedOut))
        assertEquals(Engines.Sections(engine = false, effort = true, account = true), Engines.sections(chat(null), null))
    }

    @Test
    fun `the engine choices note Gemini's tightest quota, or that it is not signed in`() {
        val status = signedIn.copy(quotas = listOf(GeminiQuota("Gemini Models", "Weekly Limit", 64.0), GeminiQuota("Gemini Models", "Five Hour Limit", 12.4)))
        val choices = Engines.engineChoices(status)
        assertEquals(listOf("claude", "gemini"), choices.map { it.value })
        assertEquals("5h 12% left", choices[1].note)
        assertFalse(choices[1].warn)
        val out = Engines.engineChoices(signedOut)[1]
        assertTrue(out.warn)
        assertEquals("Gemini — not signed in, see Settings", out.label)
    }

    @Test
    fun `a Gemini chat's model list and pill come from Gemini's models, with effort when set`() {
        val gm = listOf(
            EngineModel("gemini-4-neon", "Gemini 4 Neon", listOf("low", "medium", "high", "xhigh")),
            EngineModel("gemini-4-carbon", "Gemini 4 Carbon", listOf("low", "medium", "high")),
        )
        assertEquals(listOf("", "gemini-4-neon", "gemini-4-carbon"), Engines.geminiModelChoices(gm, null, null).map { it.first })
        val claude = listOf(ModelDescriptor("opus", "Opus 5.5"))
        val g = chat("gemini").copy(model = "gemini-4-carbon", effort = "high")
        assertEquals("Gemini 4 Carbon · high", Engines.pill(g, claude, gm))
        assertEquals("Gemini 4 Carbon", Engines.pill(g.copy(effort = null), claude, gm))
        val c = chat("claude").copy(model = "opus", effort = "high")
        assertEquals("Opus 5.5 · high", Engines.pill(c, claude, gm))
        // Both new and legacy EngineModel JSON shapes deserialize cleanly.
        val decoded = json.decodeFromString(EngineModel.serializer(), """{"value":"gemini-4-neon","displayName":"Gemini 4 Neon","effortLevels":["low","high"]}""")
        assertEquals(listOf("low", "high"), decoded.effortLevels)
        val oldDecoded = json.decodeFromString(EngineModel.serializer(), """{"value":"gemini-4-neon-high","displayName":"Gemini 4 Neon (High)"}""")
        assertNull(oldDecoded.effortLevels)
    }

    @Test
    fun `quota lines say what is left and when it resets, a past reset dropped`() {
        val status = signedIn.copy(
            quotas = listOf(
                GeminiQuota("Gemini Models", "Five Hour Limit", 100.0, java.time.Instant.parse("2026-11-25T21:59:00Z").toEpochMilli()),
                GeminiQuota("Gemini Models", "Weekly Limit", 53.4, java.time.Instant.parse("2026-11-26T10:59:00Z").toEpochMilli()),
                GeminiQuota("Claude and GPT models", "Weekly Limit", 0.0, now - 1),
            ),
        )
        assertEquals(
            listOf(
                Engines.QuotaLine("Gemini 5h 100% left · resets today 21:59", false),
                Engines.QuotaLine("Gemini 7d 53% left · resets tomorrow 10:59", false),
                Engines.QuotaLine("Claude and GPT 7d 0% left", true),
            ),
            Engines.quotaLines(status, now, utc),
        )
        assertEquals(emptyList<Engines.QuotaLine>(), Engines.quotaLines(null, now, utc))
    }

    @Test
    fun `an unknown window keeps its own words`() {
        assertEquals("Monthly Limit", Engines.windowLabel("Monthly Limit"))
        assertEquals("Gemini", Engines.groupLabel(""))
    }

    @Test
    fun `Continue on Gemini is offered on a limit notice until the chat is on Gemini`() {
        val notice = ThreadItem.Notice("k", "All Claude accounts are at their limit", true, continueOn = "gemini")
        assertTrue(Engines.offerContinue(notice, chat(null)))
        assertFalse(Engines.offerContinue(notice, chat("gemini")))
        assertFalse(Engines.offerContinue(notice.copy(continueOn = null), chat(null)))
        assertEquals("Continue on Gemini", Engines.continueLabel("gemini"))
    }

    @Test
    fun `Continue on Claude is offered while Gemini waits out its quota, until the chat is on Claude`() {
        val notice = ThreadItem.Notice("k", "Gemini's quota is used up", true, continueOn = "claude")
        assertTrue(Engines.offerContinue(notice, chat("gemini")))
        assertFalse(Engines.offerContinue(notice, chat(null)))
        assertEquals("Continue on Claude", Engines.continueLabel("claude"))
    }

    @Test
    fun `the composer asks for a message to the engine the chat runs on`() {
        assertEquals("Message Gemini…", Engines.placeholder(chat("gemini"), replying = false, oneLine = false))
        assertEquals("Message Claude…", Engines.placeholder(chat("claude"), replying = false, oneLine = false))
        assertEquals("Message Claude…", Engines.placeholder(chat(null), replying = false, oneLine = false))
        assertEquals("Message Claude…", Engines.placeholder(null, replying = false, oneLine = false))
        // A reply and the board's one-line composer say what they always said.
        assertEquals("Reply…", Engines.placeholder(chat("gemini"), replying = true, oneLine = false))
        assertEquals("Message the main agent…", Engines.placeholder(chat("gemini"), replying = false, oneLine = true))
    }

    @Test
    fun `a chat row names a Gemini model by its name, and by its id only when the list is missing`() {
        val models = listOf(EngineModel("gemini-4-neon-high", "Gemini 4 Neon (High)"))
        val gem = chat("gemini").copy(model = "gemini-4-neon-high")
        assertEquals("Gemini 4 Neon (High)", Engines.listModel(gem, models))
        assertEquals("gemini-4-neon-high", Engines.listModel(gem, emptyList()))
        assertEquals("Gemini 4 Neon (High)", Engines.listModel(chat("gemini").copy(activeModel = "gemini-4-neon-high"), models))
        // Claude's rows are as they were.
        assertEquals("opus", Engines.listModel(chat("claude").copy(model = "opus"), models))
        assertNull(Engines.listModel(chat("gemini"), models))
    }

    @Test
    fun `a Gemini quota with nothing left is marked for the error colour in the engine choice`() {
        fun gemini(vararg left: Double) =
            Engines.engineChoices(signedIn.copy(quotas = left.map { GeminiQuota("Gemini Models", "Five Hour Limit", it) }))[1]
        assertTrue(gemini(64.0, 0.0).empty)
        assertTrue("0.4% rounds to 0, as Settings shows it", gemini(0.4).empty)
        assertFalse(gemini(64.0, 1.0).empty)
        assertFalse("no quotas read", gemini().empty)
        assertFalse(Engines.engineChoices(signedIn.copy(quotas = listOf(GeminiQuota("Gemini Models", "Five Hour Limit", 0.0))))[0].empty)
        assertFalse("not signed in: the warning says so, not the quota", Engines.engineChoices(signedOut.copy(quotas = listOf(GeminiQuota("Gemini Models", "Five Hour Limit", 0.0))))[1].empty)
    }
}
