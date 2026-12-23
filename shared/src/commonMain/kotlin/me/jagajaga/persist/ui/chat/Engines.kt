package me.jagajaga.persist.ui.chat

import me.jagajaga.persist.data.CodexAccountInfo
import me.jagajaga.persist.data.CodexLimit
import me.jagajaga.persist.data.CodexStatus
import me.jagajaga.persist.data.EngineModel
import me.jagajaga.persist.data.GeminiAccountInfo
import me.jagajaga.persist.data.GeminiQuota
import me.jagajaga.persist.data.GeminiStatus
import me.jagajaga.persist.data.ModelDescriptor
import me.jagajaga.persist.data.SessionInfo
import kotlin.math.roundToInt

/**
 * Claude, Gemini or Codex: which a chat runs on, and what the screens show for
 * each. A server without Gemini or Codex sends no engine and refuses their
 * ops. Every chat on that server runs on Claude.
 */
object Engines {
    const val CLAUDE = "claude"
    const val GEMINI = "gemini"
    const val CODEX = "codex"

    fun isGemini(session: SessionInfo?): Boolean = session?.engine == GEMINI

    fun isCodex(session: SessionInfo?): Boolean = session?.engine == CODEX

    /** The engine a chat runs on; anything this app does not know, or none (an older server), is Claude. */
    fun of(session: SessionInfo?): String = when (session?.engine) {
        GEMINI -> GEMINI
        CODEX -> CODEX
        else -> CLAUDE
    }

    /** "Claude", "Gemini", "Codex": an engine as the screens name it. */
    fun name(engine: String?): String = when (engine) {
        GEMINI -> "Gemini"
        CODEX -> "Codex"
        else -> "Claude"
    }

    /** Older servers omit the engine. Leave unknown engines and unloaded chats unmarked. */
    fun tag(session: SessionInfo?): String? = session?.let {
        when (it.engine) {
            null, CLAUDE, GEMINI, CODEX -> name(it.engine)
            else -> null
        }
    }

    /** A new chat may start on Gemini only when Antigravity is signed in on the server. */
    fun offerGemini(status: GeminiStatus?, accounts: List<GeminiAccountInfo> = emptyList()): Boolean =
        status?.signedIn == true || accounts.any { it.signedIn }

    /** A new chat may start on Codex only when a ChatGPT account is signed in on the server. */
    fun offerCodex(status: CodexStatus?, accounts: List<CodexAccountInfo> = emptyList()): Boolean =
        status?.signedIn == true || accounts.any { it.signedIn && !it.loginExpired }

    /**
     * The engines a new chat can start on, Claude first; only Claude when
     * nothing else is signed in, and then no choice is shown at all.
     */
    fun newChatEngines(offerGemini: Boolean, offerCodex: Boolean): List<String> =
        listOfNotNull(CLAUDE, GEMINI.takeIf { offerGemini }, CODEX.takeIf { offerCodex })

    /** A limit notice's "Continue on <engine>": offered until the chat is on that engine. */
    fun offerContinue(notice: ThreadItem.Notice, session: SessionInfo?): Boolean {
        val target = notice.continueOn ?: return false
        return session != null && of(session) != target
    }

    /** The button's words for an offer to carry on with [engine]. */
    fun continueLabel(engine: String): String = "Continue on ${name(engine)}"

    /** The empty composer's hint: who the message goes to. */
    fun placeholder(session: SessionInfo?, replying: Boolean, oneLine: Boolean): String = when {
        replying -> "Reply…"
        oneLine -> "Message the main agent…"
        else -> "Message ${name(of(session))}…"
    }

    /**
     * The model a chat row names: a Gemini or Codex chat's by the name its
     * engine gives it, Claude's as it always was. The raw id only when the
     * list is not there (yet, or at all).
     */
    fun listModel(session: SessionInfo, geminiModels: List<EngineModel>, codexModels: List<EngineModel> = emptyList()): String? {
        val raw = session.activeModel ?: session.model ?: return null
        val models = when (of(session)) {
            GEMINI -> geminiModels
            CODEX -> codexModels
            else -> return raw
        }
        return models.firstOrNull { it.value == raw }?.displayName ?: raw
    }

    /** Which parts of the options sheet show for this chat. */
    data class Sections(
        val engine: Boolean,
        val effort: Boolean,
        val account: Boolean,
        val geminiAccount: Boolean = false,
        val codexAccount: Boolean = false,
    )

    /**
     * Each chat shows the accounts of the engine it runs on: Claude's, Gemini's
     * once the server lists them (older servers leave [geminiAccounts] empty),
     * Codex's. Effort shows on Gemini and Codex only when the selected model
     * has thinking levels. The engine choice shows wherever there is another
     * engine to choose (or the chat is already on one and needs a way back).
     */
    fun sections(
        session: SessionInfo,
        status: GeminiStatus?,
        geminiModels: List<EngineModel> = emptyList(),
        geminiAccounts: List<GeminiAccountInfo> = emptyList(),
        codex: CodexStatus? = null,
        codexModels: List<EngineModel> = emptyList(),
        codexAccounts: List<CodexAccountInfo> = emptyList(),
    ): Sections {
        val engine = of(session)
        return Sections(
            engine = engine != CLAUDE || offerGemini(status, geminiAccounts) || offerCodex(codex, codexAccounts),
            effort = when (engine) {
                GEMINI -> geminiEffortChoices(session, geminiModels).isNotEmpty()
                CODEX -> effortChoices(session, codexModels).isNotEmpty()
                else -> true
            },
            account = engine == CLAUDE,
            geminiAccount = engine == GEMINI && geminiAccounts.isNotEmpty(),
            codexAccount = engine == CODEX && codexAccounts.isNotEmpty(),
        )
    }

    /** Thinking levels the active/selected Gemini model supports; empty when none (Orchestrator or older server). */
    fun geminiEffortLevels(session: SessionInfo, models: List<EngineModel>): List<String> = effortLevels(session, models)

    /** Effort choices for a Gemini chat ("" is default), or empty when the model has no effort levels. */
    fun geminiEffortChoices(session: SessionInfo, models: List<EngineModel>): List<String> = effortChoices(session, models)

    /** Thinking levels the active/selected model of a Gemini or Codex chat supports; empty when none. */
    fun effortLevels(session: SessionInfo, models: List<EngineModel>): List<String> {
        val effective = session.model?.takeIf { it.isNotEmpty() } ?: session.activeModel ?: models.firstOrNull()?.value
        val found = models.firstOrNull { it.value == effective }
        if (found?.effortLevels != null) return found.effortLevels
        return if (models.any { it.effortLevels != null }) listOf("low", "medium", "high", "xhigh") else emptyList()
    }

    /** Effort choices for a Gemini or Codex chat ("" is default), or empty when the model has no effort levels. */
    fun effortChoices(session: SessionInfo, models: List<EngineModel>): List<String> {
        val levels = effortLevels(session, models)
        if (levels.isEmpty() && session.effort.isNullOrEmpty()) return emptyList()
        val withCurrent = if (!session.effort.isNullOrEmpty() && session.effort !in levels) levels + session.effort else levels
        return listOf("") + withCurrent
    }

    /** [empty]: the note is a quota with nothing left, shown in the error colour as in Settings. */
    data class EngineChoice(val value: String, val label: String, val note: String?, val warn: Boolean, val empty: Boolean = false)

    /**
     * Claude, then each other engine the server has (or the chat is on):
     * Gemini noting its tightest quota, Codex its fullest limit, either
     * saying when it is not signed in. A server without an engine (its status
     * null and no accounts) does not list it.
     */
    fun engineChoices(
        status: GeminiStatus?,
        accounts: List<GeminiAccountInfo> = emptyList(),
        session: SessionInfo? = null,
        codex: CodexStatus? = null,
        codexAccounts: List<CodexAccountInfo> = emptyList(),
    ): List<EngineChoice> {
        val on = session?.let(::of)
        val choices = mutableListOf(EngineChoice(CLAUDE, "Claude", null, false))
        if (status != null || accounts.isNotEmpty() || on == GEMINI) {
            val signedIn = offerGemini(status, accounts)
            val activeAccount = if (accounts.isNotEmpty()) {
                session?.let { chatGeminiAccount(it, accounts) }
                    ?: accounts.firstOrNull { it.active && it.signedIn }
                    ?: accounts.firstOrNull { it.signedIn }
            } else null
            val quotas = activeAccount?.lastUsage?.quotas ?: status?.quotas.orEmpty()
            choices += EngineChoice(
                GEMINI,
                if (signedIn) "Gemini" else "Gemini — not signed in, see Settings",
                if (signedIn) tightest(quotas) else null,
                !signedIn,
                signedIn && exhausted(quotas),
            )
        }
        if (codex != null || codexAccounts.isNotEmpty() || on == CODEX) {
            val signedIn = offerCodex(codex, codexAccounts)
            val activeAccount = if (codexAccounts.isNotEmpty()) {
                session?.takeIf { on == CODEX }?.let { chatCodexAccount(it, codexAccounts) }
                    ?: codexAccounts.firstOrNull { it.active && it.signedIn }
                    ?: codexAccounts.firstOrNull { it.signedIn }
            } else null
            val limits = activeAccount?.lastUsage?.limits ?: codex?.limits.orEmpty()
            choices += EngineChoice(
                CODEX,
                when {
                    signedIn -> "Codex"
                    codex?.installed == false -> "Codex — not installed, see Settings"
                    else -> "Codex — not signed in, see Settings"
                },
                if (signedIn) codexTightest(limits) else null,
                !signedIn,
                signedIn && codexExhausted(limits),
            )
        }
        return choices
    }

    /** Model choices for a Gemini chat, worded as for Claude: "" is the default. */
    fun geminiModelChoices(models: List<EngineModel>, chosen: String?, active: String?): List<Pair<String, String>> =
        modelChoices(models, chosen, active)

    /** Model choices for a Gemini or Codex chat, worded as for Claude: "" is the default. */
    fun modelChoices(models: List<EngineModel>, chosen: String?, active: String?): List<Pair<String, String>> =
        Options.modelChoices(asDescriptors(models), chosen, active)

    /** The composer's pill: model name plus effort when one is set. */
    fun pill(
        session: SessionInfo,
        claudeModels: List<ModelDescriptor>,
        geminiModels: List<EngineModel>,
        codexModels: List<EngineModel> = emptyList(),
    ): String = when (of(session)) {
        GEMINI -> Options.pill(session.model, session.activeModel, session.effort, asDescriptors(geminiModels))
        CODEX -> Options.pill(session.model, session.activeModel, session.effort, asDescriptors(codexModels))
        else -> Options.pill(session.model, session.activeModel, session.effort, claudeModels)
    }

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

    // ---------------------------------------------------------- Codex

    /**
     * "5h", "7d", "30m": a Codex window as Claude's are named. Codex says
     * `five_hour`, `weekly`, or `minutes_<n>` for any other length.
     */
    fun codexWindowLabel(limit: CodexLimit): String {
        when (limit.window) {
            "five_hour" -> return "5h"
            "weekly" -> return "7d"
        }
        val minutes = limit.window.removePrefix("minutes_").toIntOrNull()
        return when {
            minutes == null -> limit.label.ifBlank { limit.window }
            minutes % 1440 == 0 -> "${minutes / 1440}d"
            minutes % 60 == 0 -> "${minutes / 60}h"
            else -> "${minutes}m"
        }
    }

    /**
     * Every Codex window as Settings lists Claude's: "5h", 42, "resets today
     * 06:11". It counts what is used, as Claude does; a reset already past is
     * dropped, since that window has started over.
     */
    fun codexLimitLines(limits: List<CodexLimit>, now: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): List<Options.LimitLine> =
        limits.map { l ->
            val used = l.usedPercent.coerceIn(0.0, 100.0).roundToInt()
            Options.LimitLine(codexWindowLabel(l), used, l.resetsAt?.takeIf { it > now }?.let { "resets " + Options.resetTime(it, now, zone) }, used >= 100)
        }

    fun codexLimitLines(account: CodexAccountInfo, now: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): List<Options.LimitLine> =
        codexLimitLines(account.lastUsage?.limits.orEmpty(), now, zone)

    /** "5h 42% used": the window nearest its limit, for a short note. */
    fun codexTightest(limits: List<CodexLimit>): String? =
        limits.maxByOrNull { it.usedPercent }?.let { "${codexWindowLabel(it)} ${it.usedPercent.coerceIn(0.0, 100.0).roundToInt()}% used" }

    /** A window is used up, as Settings rounds it (99.6% is full too). */
    fun codexExhausted(limits: List<CodexLimit>): Boolean =
        limits.any { it.usedPercent.coerceIn(0.0, 100.0).roundToInt() >= 100 }

    /** "ChatGPT Plus": the plan a Codex account signed in with; null when unknown. */
    fun codexPlan(plan: String?): String? =
        plan?.trim()?.takeIf { it.isNotEmpty() }?.let { p -> "ChatGPT " + p.replaceFirstChar { it.uppercaseChar() } }

    /** Which ChatGPT account this Codex chat runs on, falling back to the active default. */
    fun chatCodexAccount(session: SessionInfo, accounts: List<CodexAccountInfo>): CodexAccountInfo? =
        if (session.codexAccount != null) {
            accounts.firstOrNull { it.configDir == session.codexAccountDir && it.name == session.codexAccount }
                ?: accounts.firstOrNull { it.name == session.codexAccount }
        } else {
            accounts.firstOrNull { it.active }
        }

    /** A Codex account row's name, and what is wrong with its login if anything. */
    fun codexAccountLabel(account: CodexAccountInfo): String = when {
        !account.signedIn -> "${account.name} — not signed in, tap to sign in"
        account.loginExpired -> "${account.name} — login expired, tap to sign in"
        else -> account.name
    }

    /** The ChatGPT login and plan under a Codex account's name: "me@example.com · ChatGPT Plus". */
    fun codexAccountDetail(account: CodexAccountInfo): String? =
        listOfNotNull(account.email?.takeIf { it.isNotBlank() && it != account.name }, codexPlan(account.plan))
            .takeIf { it.isNotEmpty() }?.joinToString(" · ")

    fun codexAccountExhausted(account: CodexAccountInfo): Boolean = codexExhausted(account.lastUsage?.limits.orEmpty())

    /** Fullest window beside a Codex account, carrying the reading's age when not in use. */
    fun codexAccountUsage(account: CodexAccountInfo, now: Long): String? {
        val reading = account.lastUsage ?: return null
        val label = codexTightest(reading.limits) ?: return null
        return if (account.active) label else "$label · ${Options.age(reading.at, now)}"
    }

    /** The account a Codex sign-in is for: "default" (or null) is ~/.codex, else a named one. */
    fun codexAccountFor(target: String?, accounts: List<CodexAccountInfo>): CodexAccountInfo? =
        if (target == null || target == "default") accounts.firstOrNull { it.configDir == null }
        else accounts.firstOrNull { it.name == target }

    /**
     * A device-code sign-in is done once the accounts the server pushes have
     * changed since it started and now show [target] signed in, its login
     * fresh. "Changed" keeps signing an account in again from ending at once,
     * on the strength of the login it had before.
     */
    fun codexLoginDone(target: String?, before: List<CodexAccountInfo>, now: List<CodexAccountInfo>): Boolean {
        val account = codexAccountFor(target, now) ?: return false
        if (!account.signedIn || account.loginExpired) return false
        val was = codexAccountFor(target, before)
        return was == null || !was.signedIn || was.loginExpired || was != account
    }
}
