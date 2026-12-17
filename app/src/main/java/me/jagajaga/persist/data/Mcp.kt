package me.jagajaga.persist.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/**
 * The chat's MCP servers, as the daemon reports them for `/mcp` (McpPanel in
 * shared/src/protocol.ts). The daemon decides what each row may do (the can*
 * flags); the app only shows it and asks.
 */
@Serializable
data class McpServerRow(
    val name: String,
    /** As sent; read [state] instead, which knows what an unknown word means. */
    val status: String = "configured",
    val scope: String? = null,
    val transport: String? = null,
    val target: String? = null,
    val error: String? = null,
    val tools: Int? = null,
    val canSignIn: Boolean = false,
    val canSignOut: Boolean = false,
    val canReconnect: Boolean = false,
    val canToggle: Boolean = false,
    /** Said instead of a button: a claude.ai connector is signed in on claude.ai, not here. */
    val note: String? = null,
) {
    val state: McpState get() = McpState.of(status)
}

@Serializable
data class McpPanel(
    val engine: String = "claude",
    val servers: List<McpServerRow> = emptyList(),
    val note: String? = null,
    /** Why the action just asked for didn't work, though the list came back: a reconnect that still needs sign-in. */
    val error: String? = null,
)

@Serializable
data class McpSignIn(
    val server: String,
    val authUrl: String,
    val redirectUri: String? = null,
    val callbackPort: Int? = null,
)

/** A server's state, in the order the sheet shows them: what needs you first. */
enum class McpState(val wire: String, val heading: String) {
    NeedsAuth("needs-auth", "Needs sign-in"),
    Failed("failed", "Failed"),
    Pending("pending", "Connecting"),
    Connected("connected", "Connected"),
    Disabled("disabled", "Disabled"),
    /** Antigravity's list: what is configured, with no live status. */
    Configured("configured", "Configured");

    companion object {
        /** A word from a later daemon is shown as configured: known to exist, state unknown. */
        fun of(wire: String?): McpState = entries.firstOrNull { it.wire == wire } ?: Configured
    }
}

object Mcp {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

    fun panel(element: JsonElement): McpPanel = json.decodeFromJsonElement(McpPanel.serializer(), element)
    fun signIn(element: JsonElement): McpSignIn = json.decodeFromJsonElement(McpSignIn.serializer(), element)

    /** `/mcp`, or `/mcp` and words after it: opens the sheet rather than going to the model. */
    fun isCommand(text: String): Boolean = COMMAND.containsMatchIn(text.trim())

    private val COMMAND = Regex("""^/mcp(\s|$)""", RegexOption.IGNORE_CASE)

    /** The servers under their headings, in [McpState] order, each group by name; empty groups left out. */
    fun groups(servers: List<McpServerRow>): List<Pair<McpState, List<McpServerRow>>> =
        McpState.entries.mapNotNull { state ->
            servers.filter { it.state == state }.sortedBy { it.name.lowercase() }.takeIf { it.isNotEmpty() }?.let { state to it }
        }

    /** "4 connected · 2 need sign-in · 1 failed", in the groups' order. */
    fun summary(servers: List<McpServerRow>): String {
        if (servers.isEmpty()) return "No MCP servers"
        val parts = McpState.entries.mapNotNull { state ->
            val n = servers.count { it.state == state }
            if (n == 0) null else "$n " + when (state) {
                McpState.NeedsAuth -> if (n == 1) "needs sign-in" else "need sign-in"
                McpState.Failed -> "failed"
                McpState.Pending -> "connecting"
                McpState.Connected -> "connected"
                McpState.Disabled -> "disabled"
                McpState.Configured -> "configured"
            }
        }
        return parts.joinToString(" · ")
    }

    /** "user · http", what of the two is known; a claude.ai connector says so, as VS Code does. */
    fun origin(row: McpServerRow): String? =
        if (row.scope == "claudeai") "claude.ai connector" else listOfNotNull(row.scope?.takeIf { it.isNotBlank() }, row.transport?.takeIf { it.isNotBlank() })
            .joinToString(" · ").ifEmpty { null }

    /** "12 tools", only when connected and counted. */
    fun toolCount(row: McpServerRow): String? =
        if (row.state != McpState.Connected || row.tools == null) null else if (row.tools == 1) "1 tool" else "${row.tools} tools"

    sealed interface Paste {
        data object Empty : Paste
        /** Sent as it is; the hint says it may not be the address wanted. */
        data class Doubtful(val hint: String) : Paste
        data object Fine : Paste
    }

    /** Light checks only: the daemon judges the address; this catches an empty field and an obviously wrong paste. */
    fun checkPaste(text: String): Paste {
        val t = text.trim()
        return when {
            t.isEmpty() -> Paste.Empty
            !t.contains("code=") -> Paste.Doubtful("That may not be the right address: the one the browser lands on contains \"code=\".")
            else -> Paste.Fine
        }
    }

    /** What an older daemon's refusal means here. */
    fun explain(message: String?): String = when {
        message == null -> "That didn't work"
        message.startsWith("Unknown op", ignoreCase = true) -> "This server's Claude Persist is too old for /mcp; update it."
        else -> message
    }
}
