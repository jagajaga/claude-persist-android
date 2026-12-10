package me.jagajaga.persist.ui.chat

import me.jagajaga.persist.data.EngineModel
import me.jagajaga.persist.data.GeminiStatus
import me.jagajaga.persist.data.ModelDescriptor
import me.jagajaga.persist.data.SessionInfo
import kotlin.math.roundToInt

/**
 * Claude or Gemini: which a chat runs on, and what the screens show for each.
 * A server without Gemini sends no engine and refuses the Gemini ops; every
 * chat is then Claude and nothing here shows.
 */
object Engines {
    const val CLAUDE = "claude"
    const val GEMINI = "gemini"

    fun isGemini(session: SessionInfo?): Boolean = session?.engine == GEMINI

    /** What the marker on a chat says; null for Claude, which stays unmarked as it always was. */
    fun tag(session: SessionInfo): String? = if (isGemini(session)) "Gemini" else null

    /** A new chat may start on Gemini only when Antigravity is signed in on the server. */
    fun offerGemini(status: GeminiStatus?): Boolean = status?.signedIn == true

    /** A limit notice's "Continue on Gemini/Claude": offered until the chat is on that engine. */
    fun offerContinue(notice: ThreadItem.Notice, session: SessionInfo?): Boolean {
        val target = notice.continueOn ?: return false
        return session != null && (if (isGemini(session)) GEMINI else CLAUDE) != target
    }

    /** The button's words for an offer to carry on with [engine]. */
    fun continueLabel(engine: String): String = if (engine == GEMINI) "Continue on Gemini" else "Continue on Claude"

    /** The empty composer's hint: who the message goes to. */
    fun placeholder(session: SessionInfo?, replying: Boolean, oneLine: Boolean): String = when {
        replying -> "Reply…"
        oneLine -> "Message the main agent…"
        isGemini(session) -> "Message Gemini…"
        else -> "Message Claude…"
    }

    /**
     * The model a chat row names: a Gemini chat's by the name Antigravity
     * gives it, Claude's as it always was. The raw id only when the list is
     * not there (yet, or at all).
     */
    fun listModel(session: SessionInfo, geminiModels: List<EngineModel>): String? {
        val raw = session.activeModel ?: session.model ?: return null
        return if (isGemini(session)) geminiModels.firstOrNull { it.value == raw }?.displayName ?: raw else raw
    }

    /** Which parts of the options sheet show for this chat. */
    data class Sections(val engine: Boolean, val effort: Boolean, val account: Boolean)

    /**
     * Gemini has no Claude account, and shows Effort only when the selected
     * model supports thinking levels (Orchestrators manage thinking themselves
     * and older servers send flat model+effort rows). The engine choice shows
     * wherever there is a second engine to choose (or the chat is already on it
     * and needs a way back).
     */
    fun sections(session: SessionInfo, status: GeminiStatus?, geminiModels: List<EngineModel> = emptyList()): Sections {
        val gemini = isGemini(session)
        return Sections(
            engine = gemini || offerGemini(status),
            effort = !gemini || geminiEffortChoices(session, geminiModels).isNotEmpty(),
            account = !gemini,
        )
    }

    /** Thinking levels the active/selected Gemini model supports; empty when none (Orchestrator or older server). */
    fun geminiEffortLevels(session: SessionInfo, models: List<EngineModel>): List<String> {
        val effective = session.model?.takeIf { it.isNotEmpty() } ?: session.activeModel ?: models.firstOrNull()?.value
        val found = models.firstOrNull { it.value == effective }
        if (found?.effortLevels != null) return found.effortLevels
        return if (models.any { it.effortLevels != null }) listOf("low", "medium", "high", "xhigh") else emptyList()
    }

    /** Effort choices for a Gemini chat ("" is default), or empty when the model has no effort levels. */
    fun geminiEffortChoices(session: SessionInfo, models: List<EngineModel>): List<String> {
        val levels = geminiEffortLevels(session, models)
        if (levels.isEmpty() && session.effort.isNullOrEmpty()) return emptyList()
        val withCurrent = if (!session.effort.isNullOrEmpty() && session.effort !in levels) levels + session.effort else levels
        return listOf("") + withCurrent
    }

    /** [empty]: the note is a quota with nothing left, shown in the error colour as in Settings. */
    data class EngineChoice(val value: String, val label: String, val note: String?, val warn: Boolean, val empty: Boolean = false)

    /** Claude and Gemini, Gemini noting its tightest quota, or that it isn't signed in. */
    fun engineChoices(status: GeminiStatus?): List<EngineChoice> {
        val signedIn = offerGemini(status)
        return listOf(
            EngineChoice(CLAUDE, "Claude", null, false),
            EngineChoice(
                GEMINI,
                if (signedIn) "Gemini" else "Gemini — not signed in, see Settings",
                if (signedIn) status?.let { tightest(it) } else null,
                !signedIn,
                signedIn && status?.let { exhausted(it) } == true,
            ),
        )
    }

    /** Model choices for a Gemini chat, worded as for Claude: "" is the default. */
    fun geminiModelChoices(models: List<EngineModel>, chosen: String?, active: String?): List<Pair<String, String>> =
        Options.modelChoices(asDescriptors(models), chosen, active)

    /** The composer's pill: model name plus effort when one is set. */
    fun pill(session: SessionInfo, claudeModels: List<ModelDescriptor>, geminiModels: List<EngineModel>): String =
        if (isGemini(session)) Options.pill(session.model, session.activeModel, session.effort, asDescriptors(geminiModels))
        else Options.pill(session.model, session.activeModel, session.effort, claudeModels)

    private fun asDescriptors(models: List<EngineModel>) = models.map { ModelDescriptor(it.value, it.displayName, effortLevels = it.effortLevels) }

    /** One Gemini quota as Settings lists it. */
    data class QuotaLine(val text: String, val empty: Boolean)

    /**
     * "Gemini 5h 100% left · resets today 06:11". Antigravity counts what is
     * left, Claude what is used; the word "left" keeps the two apart. A reset
     * already past is dropped, as for Claude.
     */
    fun quotaLines(status: GeminiStatus?, now: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): List<QuotaLine> =
        status?.quotas.orEmpty().map { q ->
            val left = q.remaining.coerceIn(0.0, 100.0).roundToInt()
            val resets = q.resetsAt?.takeIf { it > now }?.let { " · resets " + Options.resetTime(it, now, zone) } ?: ""
            QuotaLine("${groupLabel(q.group)} ${windowLabel(q.window)} $left% left$resets", left <= 0)
        }

    /** "5h 12% left": the quota nearest running out, for a short note. */
    fun tightest(status: GeminiStatus): String? =
        status.quotas.minByOrNull { it.remaining }?.let { q -> "${windowLabel(q.window)} ${q.remaining.coerceIn(0.0, 100.0).roundToInt()}% left" }

    /** The tightest quota has nothing left, as Settings counts it (rounded, so 0.4% is empty too). */
    fun exhausted(status: GeminiStatus): Boolean =
        status.quotas.minByOrNull { it.remaining }?.let { it.remaining.coerceIn(0.0, 100.0).roundToInt() <= 0 } == true

    /** "Gemini Models" -> "Gemini", "Claude and GPT models" -> "Claude and GPT". */
    fun groupLabel(group: String): String = group.trim().replace(Regex("\\s+models$", RegexOption.IGNORE_CASE), "").ifEmpty { "Gemini" }

    /** "Five Hour Limit" -> "5h", "Weekly Limit" -> "7d", as Claude's windows are named; anything else as it came. */
    fun windowLabel(window: String): String {
        val w = window.trim().lowercase().removeSuffix(" limit").trim()
        return when (w) {
            "five hour", "5 hour", "5h" -> "5h"
            "weekly", "seven day", "7 day", "7d" -> "7d"
            "daily", "day" -> "1d"
            else -> window.trim().ifEmpty { "quota" }
        }
    }
}
