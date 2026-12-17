package me.jagajaga.persist.ui.chat

import me.jagajaga.persist.data.EngineModel
import me.jagajaga.persist.data.GeminiAccountInfo
import me.jagajaga.persist.data.GeminiQuota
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
    fun offerGemini(status: GeminiStatus?, accounts: List<GeminiAccountInfo> = emptyList()): Boolean =
        status?.signedIn == true || accounts.any { it.signedIn }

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
    data class Sections(
        val engine: Boolean,
        val effort: Boolean,
        val account: Boolean,
        val geminiAccount: Boolean = false,
    )

    /**
     * Claude chats show Claude's account; Gemini chats show Gemini's account once
     * the server supports `listGeminiAccounts` (older servers leave [geminiAccounts]
     * empty so the section stays hidden). Effort shows on Gemini only when the
     * selected model supports thinking levels. The engine choice shows wherever
     * there is a second engine to choose (or the chat is already on it and needs
     * a way back).
     */
    fun sections(
        session: SessionInfo,
        status: GeminiStatus?,
        geminiModels: List<EngineModel> = emptyList(),
        geminiAccounts: List<GeminiAccountInfo> = emptyList(),
    ): Sections {
        val gemini = isGemini(session)
        return Sections(
            engine = gemini || offerGemini(status, geminiAccounts),
            effort = !gemini || geminiEffortChoices(session, geminiModels).isNotEmpty(),
            account = !gemini,
            geminiAccount = gemini && geminiAccounts.isNotEmpty(),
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
    fun engineChoices(
        status: GeminiStatus?,
        accounts: List<GeminiAccountInfo> = emptyList(),
        session: SessionInfo? = null,
    ): List<EngineChoice> {
        val signedIn = offerGemini(status, accounts)
        val activeAccount = if (accounts.isNotEmpty()) {
            session?.let { chatGeminiAccount(it, accounts) }
                ?: accounts.firstOrNull { it.active && it.signedIn }
                ?: accounts.firstOrNull { it.signedIn }
        } else null
        val quotas = activeAccount?.lastUsage?.quotas ?: status?.quotas.orEmpty()
        return listOf(
            EngineChoice(CLAUDE, "Claude", null, false),
            EngineChoice(
                GEMINI,
                if (signedIn) "Gemini" else "Gemini — not signed in, see Settings",
                if (signedIn) tightest(quotas) else null,
                !signedIn,
                signedIn && exhausted(quotas),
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
    fun quotaLines(quotas: List<GeminiQuota>, now: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): List<QuotaLine> =
        quotas.map { q ->
            val left = q.remaining.coerceIn(0.0, 100.0).roundToInt()
            val resets = q.resetsAt?.takeIf { it > now }?.let { " · resets " + Options.resetTime(it, now, zone) } ?: ""
            QuotaLine("${groupLabel(q.group)} ${windowLabel(q.window)} $left% left$resets", left <= 0)
        }

    fun quotaLines(status: GeminiStatus?, now: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): List<QuotaLine> =
        quotaLines(status?.quotas.orEmpty(), now, zone)

    fun quotaLines(account: GeminiAccountInfo, now: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): List<QuotaLine> =
        quotaLines(account.lastUsage?.quotas.orEmpty(), now, zone)

    /**
     * The Gemini-models quota nearest running out. Antigravity also reports a
     * "Claude and GPT models" bucket; a note beside "Gemini" reading 0% because
     * that one ran dry would say Gemini is out when it is not, so the other
     * buckets count only when no Gemini bucket is reported at all.
     */
    private fun tightestQuota(quotas: List<GeminiQuota>): GeminiQuota? =
        (quotas.filter { it.group.contains("gemini", ignoreCase = true) }.ifEmpty { quotas }).minByOrNull { it.remaining }

    /** "5h 12% left": the quota nearest running out, for a short note. */
    fun tightest(quotas: List<GeminiQuota>): String? =
        tightestQuota(quotas)?.let { q -> "${windowLabel(q.window)} ${q.remaining.coerceIn(0.0, 100.0).roundToInt()}% left" }

    fun tightest(status: GeminiStatus): String? = tightest(status.quotas)

    /** The tightest quota has nothing left, as Settings counts it (rounded, so 0.4% is empty too). */
    fun exhausted(quotas: List<GeminiQuota>): Boolean =
        tightestQuota(quotas)?.let { it.remaining.coerceIn(0.0, 100.0).roundToInt() <= 0 } == true

    fun exhausted(status: GeminiStatus): Boolean = exhausted(status.quotas)

    /** Which Google account this Gemini chat runs on, falling back to the active default. */
    fun chatGeminiAccount(session: SessionInfo, accounts: List<GeminiAccountInfo>): GeminiAccountInfo? =
        if (session.geminiAccount != null) {
            accounts.firstOrNull { it.configDir == session.geminiAccountDir && it.name == session.geminiAccount }
                ?: accounts.firstOrNull { it.name == session.geminiAccount }
        } else {
            accounts.firstOrNull { it.active }
        }

    /**
     * A Gemini account row's name, and what is wrong with its login if
     * anything. The email goes on a line of its own ([geminiAccountEmail]),
     * so a long one is cut short there instead of breaking mid-word.
     */
    fun geminiAccountLabel(account: GeminiAccountInfo): String = when {
        !account.signedIn -> "${account.name} — not signed in, tap to sign in"
        account.loginExpired -> "${account.name} — login expired, tap to sign in"
        else -> account.name
    }

    /** The Google login under a Gemini account's name; null when there is none, or it is the name. */
    fun geminiAccountEmail(account: GeminiAccountInfo): String? =
        account.email?.takeIf { it.isNotBlank() && it != account.name }

    /** The account's tightest quota has nothing left: its note is shown in the error colour, as in Settings. */
    fun geminiAccountExhausted(account: GeminiAccountInfo): Boolean = exhausted(account.lastUsage?.quotas.orEmpty())

    /** Tightest quota note beside a Gemini account, carrying reading age when inactive. */
    fun geminiAccountUsage(account: GeminiAccountInfo, now: Long): String? {
        val reading = account.lastUsage ?: return null
        val label = tightest(reading.quotas) ?: return null
        return if (account.active) label else "$label · ${Options.age(reading.at, now)}"
    }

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
