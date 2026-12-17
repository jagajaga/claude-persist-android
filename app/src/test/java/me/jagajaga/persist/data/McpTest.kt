package me.jagajaga.persist.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpTest {
    private fun row(name: String, status: String, tools: Int? = null) = McpServerRow(name = name, status = status, tools = tools)

    @Test
    fun `a panel parses, ignoring fields it doesn't know and reading an unknown status as configured`() {
        val panel = Mcp.panel(
            Json.parseToJsonElement(
                """
                {"engine":"claude","note":"From ~/.claude.json","error":"Server status: needs-auth","later":{"x":1},
                 "servers":[
                  {"name":"linear","status":"needs-auth","scope":"user","transport":"http","target":"https://mcp.example.com/linear",
                   "canSignIn":true,"canSignOut":false,"canReconnect":true,"canToggle":true,"color":"blue"},
                  {"name":"github","status":"connected","tools":31,"canSignIn":false,"canSignOut":true,"canReconnect":true,"canToggle":true},
                  {"name":"acme-docs","status":"sleeping","canSignIn":false,"canSignOut":false,"canReconnect":false,"canToggle":false},
                  {"name":"claude.ai Sentry Demo","status":"needs-auth","note":"Sign in to it on claude.ai, under Settings › Connectors."}
                 ]}
                """,
            ),
        )
        assertEquals("claude", panel.engine)
        assertEquals("From ~/.claude.json", panel.note)
        assertEquals("Server status: needs-auth", panel.error)
        assertEquals(4, panel.servers.size)
        with(panel.servers[0]) {
            assertEquals(McpState.NeedsAuth, state)
            assertEquals("https://mcp.example.com/linear", target)
            assertTrue(canSignIn && canReconnect && canToggle && !canSignOut)
        }
        assertEquals(31, panel.servers[1].tools)
        assertEquals(McpState.Configured, panel.servers[2].state)
        // A row with no flags at all has no actions, only its note.
        with(panel.servers[3]) {
            assertFalse(canSignIn || canSignOut || canReconnect || canToggle)
            assertEquals("Sign in to it on claude.ai, under Settings › Connectors.", note)
        }
    }

    @Test
    fun `a sign-in parses with or without its optional fields`() {
        val full = Mcp.signIn(Json.parseToJsonElement("""{"server":"linear","authUrl":"https://auth.example.com/a?x=1","redirectUri":"http://localhost:51234/callback","callbackPort":51234,"extra":true}"""))
        assertEquals(McpSignIn("linear", "https://auth.example.com/a?x=1", "http://localhost:51234/callback", 51234), full)
        val bare = Mcp.signIn(Json.parseToJsonElement("""{"server":"linear","authUrl":"https://auth.example.com/a"}"""))
        assertNull(bare.redirectUri)
        assertNull(bare.callbackPort)
    }

    @Test
    fun `servers group by status, what needs you first, each group by name`() {
        val servers = listOf(
            row("zeta", "connected"), row("Alpha", "connected"), row("old", "disabled"), row("gem", "configured"),
            row("slow", "pending"), row("broken", "failed"), row("linear", "needs-auth"), row("weird", "whatever"),
        )
        val groups = Mcp.groups(servers)
        assertEquals(
            listOf(McpState.NeedsAuth, McpState.Failed, McpState.Pending, McpState.Connected, McpState.Disabled, McpState.Configured),
            groups.map { it.first },
        )
        assertEquals(listOf("Alpha", "zeta"), groups[3].second.map { it.name })
        assertEquals(listOf("gem", "weird"), groups[5].second.map { it.name })
        assertEquals(listOf("Needs sign-in", "Failed", "Connecting", "Connected", "Disabled", "Configured"), McpState.entries.map { it.heading })
        // Empty groups are left out.
        assertEquals(listOf(McpState.Connected), Mcp.groups(listOf(row("a", "connected"))).map { it.first })
    }

    @Test
    fun `the summary counts each state in the groups' order`() {
        val servers = listOf(
            row("a", "connected"), row("b", "connected"), row("c", "connected"), row("d", "connected"),
            row("e", "needs-auth"), row("f", "needs-auth"), row("g", "failed"),
        )
        assertEquals("2 need sign-in · 1 failed · 4 connected", Mcp.summary(servers))
        assertEquals("1 needs sign-in", Mcp.summary(listOf(row("e", "needs-auth"))))
        assertEquals("1 connecting · 1 disabled · 2 configured", Mcp.summary(listOf(row("p", "pending"), row("d", "disabled"), row("x", "configured"), row("y", "nope"))))
        assertEquals("No MCP servers", Mcp.summary(emptyList()))
    }

    @Test
    fun `unsigned claude ai connectors leave the groups for the fold, signed-in or failed ones stay`() {
        fun connector(name: String, status: String) = McpServerRow(name = name, status = status, scope = "claudeai", transport = "claudeai-proxy")
        val servers = listOf(
            row("acme-docs", "needs-auth"), row("files", "connected"),
            connector("claude.ai Gmail", "needs-auth"), connector("claude.ai asana", "needs-auth"), connector("Box", "needs-auth"),
            connector("claude.ai Notes", "connected"), connector("claude.ai Wiki", "failed"),
            // Not a connector, though named like one: it stays under Needs sign-in.
            row("claude.ai Lookalike", "needs-auth"),
        )
        val groups = Mcp.groups(servers).toMap()
        assertEquals(listOf("acme-docs", "claude.ai Lookalike"), groups[McpState.NeedsAuth]!!.map { it.name })
        assertEquals(listOf("claude.ai Notes", "files"), groups[McpState.Connected]!!.map { it.name })
        assertEquals(listOf("claude.ai Wiki"), groups[McpState.Failed]!!.map { it.name })
        // Ordered by the name shown, which drops the prefix only where it is there.
        val folded = Mcp.unsignedConnectors(servers)
        assertEquals(listOf("claude.ai asana", "Box", "claude.ai Gmail"), folded.map { it.name })
        assertEquals(listOf("asana", "Box", "Gmail"), folded.map { Mcp.connectorName(it.name) })
        assertEquals("claude.ai ", Mcp.connectorName("claude.ai "))
        assertEquals("2 need sign-in · 1 failed · 2 connected · 3 claude.ai not signed in", Mcp.summary(servers))
        assertEquals("1 claude.ai not signed in", Mcp.summary(listOf(connector("claude.ai X", "needs-auth"))))
        // Only connectors folded: the needs-sign-in group is gone, not shown empty.
        assertEquals(emptyList<McpState>(), Mcp.groups(listOf(connector("claude.ai X", "needs-auth"))).map { it.first })
    }

    @Test
    fun `scope, transport and tool count read as short lines`() {
        assertEquals("user · http", Mcp.origin(McpServerRow("a", scope = "user", transport = "http")))
        assertEquals("stdio", Mcp.origin(McpServerRow("a", transport = "stdio")))
        assertNull(Mcp.origin(McpServerRow("a", scope = "")))
        assertEquals("claude.ai connector", Mcp.origin(McpServerRow("a", scope = "claudeai", transport = "claudeai-proxy")))
        assertEquals("12 tools", Mcp.toolCount(row("a", "connected", 12)))
        assertEquals("1 tool", Mcp.toolCount(row("a", "connected", 1)))
        assertNull(Mcp.toolCount(row("a", "failed", 12)))
        assertNull(Mcp.toolCount(row("a", "connected")))
    }

    @Test
    fun `slash mcp opens the sheet, and nothing else does`() {
        for (yes in listOf("/mcp", " /MCP ", "/mcp foo", "/Mcp\n", "/mcp\tlist")) assertTrue("'$yes'", Mcp.isCommand(yes))
        for (no in listOf("/mcpx", "hello /mcp", "mcp", "/mc", "", "/compact", "//mcp")) assertFalse("'$no'", Mcp.isCommand(no))
    }

    @Test
    fun `the pasted address is checked only lightly`() {
        assertEquals(Mcp.Paste.Empty, Mcp.checkPaste("   "))
        assertTrue(Mcp.checkPaste("http://localhost:51234/") is Mcp.Paste.Doubtful)
        assertEquals(Mcp.Paste.Fine, Mcp.checkPaste(" http://localhost:51234/callback?code=abc&state=xyz "))
    }

    @Test
    fun `an older daemon's refusal says to update it, other errors pass through`() {
        assertEquals("This server's Claude Persist is too old for /mcp; update it.", Mcp.explain("Unknown op: mcpServers"))
        assertEquals("No such server: linear", Mcp.explain("No such server: linear"))
        assertEquals("That didn't work", Mcp.explain(null))
    }
}
