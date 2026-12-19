package me.jagajaga.persist.ui.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import me.jagajaga.persist.data.OutgoingMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadModelTest {
    private var seq = 0
    private fun ev(json: String): JsonObject =
        Json.parseToJsonElement("""{"seq":${seq++},"ts":1700000000000,"event":$json}""").jsonObject

    @Test
    fun `a tool call and its result become one card`() {
        val items = ThreadModel.build(
            listOf(
                ev("""{"type":"tool_use","toolUseId":"t1","toolName":"Bash","input":{"command":"ls -la"}}"""),
                ev("""{"type":"tool_result","toolUseId":"t1","summary":"total 8","isError":false}"""),
            ),
            emptyList(),
        )
        val tool = items.single() as ThreadItem.Tool
        assertEquals("Bash", tool.name)
        assertEquals("ls -la", tool.label)
        assertEquals("total 8", tool.result)
        assertTrue(tool.done)
    }

    @Test
    fun `a tool still running has no result yet`() {
        val tool = ThreadModel.build(listOf(ev("""{"type":"tool_use","toolUseId":"t1","toolName":"Read","input":{"file_path":"/a/b.kt"}}""")), emptyList())
            .single() as ThreadItem.Tool
        assertEquals("/a/b.kt", tool.label)
        assertEquals(false, tool.done)
    }

    /** An open request needs buttons; an answered one must not offer them again. */
    @Test
    fun `a permission request is open until resolved`() {
        val open = ThreadModel.build(listOf(ev("""{"type":"permission_request","requestId":"r1","toolName":"Bash","input":{"command":"rm x"}}""")), emptyList())
        assertEquals(false, (open.single() as ThreadItem.Permission).resolved)
        val resolved = ThreadModel.build(
            listOf(
                ev("""{"type":"permission_request","requestId":"r2","toolName":"Bash","input":{"command":"rm x"}}"""),
                ev("""{"type":"permission_resolved","requestId":"r2","allowed":true}"""),
            ),
            emptyList(),
        )
        val p = resolved.single() as ThreadItem.Permission
        assertTrue(p.resolved)
        assertEquals(true, p.allowed)
    }

    @Test
    fun `questions carry their options, and their answers once given`() {
        val items = ThreadModel.build(
            listOf(
                ev("""{"type":"question_request","requestId":"q1","questions":[{"question":"Which?","header":"Pick","options":[{"label":"A","description":"first"},{"label":"B"}]}]}"""),
                ev("""{"type":"permission_resolved","requestId":"q1","allowed":true,"answers":{"Which?":"B"}}"""),
            ),
            emptyList(),
        )
        val q = items.single() as ThreadItem.Question
        assertEquals(listOf("A", "B"), q.questions.single().options.map { it.first })
        assertTrue(q.resolved)
        assertEquals("B", q.answers["Which?"])
    }

    /** Written on the phone and not yet confirmed: shown in place, as sending. */
    @Test
    fun `queued messages show as sending until the server has them`() {
        val queued = OutgoingMessage("phone-1", "s1", "hello", 0)
        val before = ThreadModel.build(emptyList(), listOf(queued))
        assertTrue((before.single() as ThreadItem.User).sending)
        val after = ThreadModel.build(
            listOf(ev("""{"type":"user_message","text":"hello","clientMessageId":"phone-1"}""")),
            listOf(queued),
        )
        assertEquals("shown once, as delivered", 1, after.size)
        assertEquals(false, (after.single() as ThreadItem.User).sending)
    }

    @Test
    fun `turn footer reads like the panel`() {
        val footer = ThreadModel.build(listOf(ev("""{"type":"result","summary":"done","durationMs":8400,"turnTokens":1234}""")), emptyList())
            .single() as ThreadItem.Footer
        assertEquals("01:18 · 8.4s · 1.2k tokens", ThreadModel.footerText(footer) { "01:18" })
    }

    @Test
    fun `error statuses are shown, routine ones without detail are not`() {
        val items = ThreadModel.build(
            listOf(
                ev("""{"type":"status","status":"running"}"""),
                ev("""{"type":"status","status":"error","detail":"Login expired"}"""),
            ),
            emptyList(),
        )
        val notice = items.single() as ThreadItem.Notice
        assertTrue(notice.error)
        assertEquals("Login expired", notice.text)
    }

    @Test
    fun `tool labels follow the panel's choice of field`() {
        fun label(name: String, input: String) = ThreadModel.toolLabel(name, Json.parseToJsonElement(input))
        assertEquals("Map the app composer UI", label("Agent", """{"description":"Map the app composer UI","prompt":"..."}"""))
        assertEquals("needle", label("Grep", """{"pattern":"needle","path":"/x"}"""))
        assertEquals("one two", label("Bash", """{"command":"one\ntwo"}"""))
    }

    @Test
    fun `Antigravity tools are labelled like Claude's, in either case style`() {
        fun label(name: String, input: String) = ThreadModel.toolLabel(name, Json.parseToJsonElement(input))
        assertEquals("ls -la", label("run_command", """{"WaitMsBeforeAsync":5000,"CommandLine":"ls -la","toolSummary":"List dir"}"""))
        assertEquals("ls -la", label("RunCommand", """{"WaitMsBeforeAsync":5000,"CommandLine":"ls -la"}"""))
        assertEquals("List dir", label("run_command", """{"WaitMsBeforeAsync":5000,"toolSummary":"List dir"}"""))
        assertEquals("/tmp/a.txt", label("view_file", """{"StartLine":1,"AbsolutePath":"/tmp/a.txt"}"""))
        assertEquals("/tmp/c.txt", label("write_file", """{"Overwrite":true,"Content":"hi","Path":"/tmp/c.txt"}"""))
        assertEquals("/tmp/c.txt", label("WriteFile", """{"Overwrite":true,"Content":"hi","Path":"/tmp/c.txt"}"""))
        assertEquals("/tmp/e.kt", label("replace_file_content", """{"AllowMultiple":false,"TargetFile":"/tmp/e.kt"}"""))
        assertEquals("needle", label("grep_search", """{"Query":"needle","SearchPath":"/src"}"""))
        assertEquals("*.kt", label("find_by_name", """{"Pattern":"*.kt","SearchDirectory":"/src"}"""))
        assertEquals("compose pager", label("search_web", """{"query":"compose pager"}"""))
        assertEquals("check it", label("invoke_subagent", """{"Prompt":"check it"}"""))
        // A number or a flag is never the label.
        assertEquals("", label("run_command", """{"WaitMsBeforeAsync":5000}"""))
        assertEquals("", label("some_tool", """{"WaitMsBeforeAsync":5000,"Overwrite":true}"""))
    }

    @Test
    fun `Antigravity writes and replacements show as diffs`() {
        fun diff(name: String, input: String) = ThreadModel.diffOf(name, Json.parseToJsonElement(input))
        assertEquals(listOf(DiffLine('+', "a"), DiffLine('+', "b")), diff("write_file", """{"Path":"/w/x","Content":"a\nb"}"""))
        assertEquals(listOf(DiffLine('+', "a")), diff("WriteFile", """{"Path":"/w/x","Content":"a"}"""))
        assertEquals(
            listOf(DiffLine('-', "old"), DiffLine('+', "new")),
            diff("replace_file_content", """{"TargetFile":"/w/x","TargetContent":"old","ReplacementContent":"new"}"""),
        )
        assertEquals(
            listOf(DiffLine('-', "a"), DiffLine('+', "b"), DiffLine(' ', ""), DiffLine('-', "c"), DiffLine('+', "d")),
            diff(
                "multi_replace_file_content",
                """{"TargetFile":"/w/x","ReplacementChunks":[{"TargetContent":"a","ReplacementContent":"b"},{"TargetContent":"c","ReplacementContent":"d"}]}""",
            ),
        )
        assertNull(diff("run_command", """{"CommandLine":"ls"}"""))
    }

    @Test
    fun `Antigravity reads show their pictures and offer the file`() {
        fun tool(name: String, label: String) = ThreadItem.Tool("k", name, label, "{}", null, false, null)
        assertTrue(ThreadModel.readsImage(tool("view_file", "/w/shot.png")))
        assertTrue(ThreadModel.readsImage(tool("ReadFile", "/w/shot.png")))
        assertFalse(ThreadModel.readsImage(tool("write_file", "/w/out.png")))
        assertTrue(ThreadModel.opensFile(tool("write_file", "/w/out.txt")))
        assertFalse(ThreadModel.opensFile(tool("run_command", "/w/script.sh")))

        val events = listOf(
            obj("""{"seq":1,"event":{"type":"tool_use","toolUseId":"t1","toolName":"read_file","input":{"Path":"/w/one.png"}}}"""),
            obj("""{"seq":2,"event":{"type":"tool_use","toolUseId":"t2","toolName":"view_file","input":{"AbsolutePath":"/w/two.mp4"}}}"""),
        )
        assertEquals(listOf("/w/one.png", "/w/two.mp4"), ThreadModel.media(ThreadModel.build(events, emptyList())))
    }

    @Test
    fun `the prompt bar shows the newest message`() {
        val items = ThreadModel.build(
            listOf(ev("""{"type":"user_message","text":"first"}"""), ev("""{"type":"user_message","text":"second"}""")),
            emptyList(),
        )
        assertEquals("second", ThreadModel.lastPrompt(items))
    }

    @Test
    fun `an uploaded file shows the name that was picked`() {
        assertEquals("report.pdf", attachmentName("/home/me/.claude-persist/uploads/s1/0f8e2b1a-1c2d-4e5f-8a9b-0123456789ab-report.pdf"))
        assertEquals("notes.txt", attachmentName("/w/project/notes.txt"))
    }

    @Test
    fun `the context ring reads the newest turn that reported it`() {
        val events = listOf(
            kotlinx.serialization.json.Json.parseToJsonElement("""{"seq":1,"event":{"type":"result","contextTokens":100000,"contextWindow":1000000}}""") as JsonObject,
            kotlinx.serialization.json.Json.parseToJsonElement("""{"seq":2,"event":{"type":"result","contextTokens":250000,"contextWindow":1000000}}""") as JsonObject,
            kotlinx.serialization.json.Json.parseToJsonElement("""{"seq":3,"event":{"type":"result","durationMs":5}}""") as JsonObject,
        )
        assertEquals(0.25, ThreadModel.contextFill(events)!!, 1e-9)
        assertEquals(null, ThreadModel.contextFill(emptyList()))
    }

    private fun obj(json: String) = kotlinx.serialization.json.Json.parseToJsonElement(json) as JsonObject

    @Test
    fun `an edit is shown as the lines it removed and the lines it added`() {
        val diff = ThreadModel.diffOf("Edit", obj("""{"file_path":"/a.kt","old_string":"val x = 1\nval y = 2","new_string":"val x = 3"}"""))!!
        assertEquals(listOf('-' to "val x = 1", '-' to "val y = 2", '+' to "val x = 3"), diff.map { it.sign to it.text })
        assertEquals(listOf('+' to "hello"), ThreadModel.diffOf("Write", obj("""{"file_path":"/n.txt","content":"hello"}"""))!!.map { it.sign to it.text })
        assertEquals(null, ThreadModel.diffOf("Bash", obj("""{"command":"ls"}""")))
    }

    @Test
    fun `todos come out as a checklist with their state`() {
        val todos = ThreadModel.todosOf("TodoWrite", obj("""{"todos":[{"content":"Build","status":"completed"},{"content":"Test","status":"in_progress","activeForm":"Testing"}]}"""))!!
        assertEquals(listOf("completed", "in_progress"), todos.map { it.status })
        assertEquals("Testing", todos[1].activeForm)
    }

    @Test
    fun `what is waiting on you, and every prompt newest first`() {
        val events = listOf(
            obj("""{"seq":1,"ts":10,"event":{"type":"user_message","text":"first"}}"""),
            obj("""{"seq":2,"ts":20,"event":{"type":"permission_request","requestId":"r1","toolName":"Bash","input":{}}}"""),
            obj("""{"seq":3,"ts":30,"event":{"type":"permission_resolved","requestId":"r1","allowed":true}}"""),
            obj("""{"seq":4,"ts":40,"event":{"type":"user_message","text":"second"}}"""),
            obj("""{"seq":5,"ts":50,"event":{"type":"permission_request","requestId":"r2","toolName":"Write","input":{}}}"""),
        )
        val items = ThreadModel.build(events, emptyList())
        assertEquals(listOf("Write"), ThreadModel.waiting(items).map { (it.second as ThreadItem.Permission).toolName })
        assertEquals(listOf("second", "first"), ThreadModel.prompts(items).map { it.second })
        assertEquals(40L, ThreadModel.turnStart(events))
    }

    @Test
    fun `the gallery is every picture and video in the chat, in order, once`() {
        val events = listOf(
            obj("""{"seq":1,"event":{"type":"user_message","text":"look","attachments":[{"kind":"image","label":"a.png","path":"/up/a.png"}]}}"""),
            obj("""{"seq":2,"event":{"type":"tool_use","toolUseId":"t","toolName":"Read","input":{"file_path":"/w/b.jpg"}}}"""),
            obj("""{"seq":3,"event":{"type":"tool_result","toolUseId":"t","summary":"ok"}}"""),
            obj("""{"seq":4,"event":{"type":"assistant_text","text":"Cut /w/c.mp4 from /w/b.jpg; log in /w/run.log"}}"""),
        )
        assertEquals(listOf("/up/a.png", "/w/b.jpg", "/w/c.mp4"), ThreadModel.media(ThreadModel.build(events, emptyList())))
    }

    @Test
    fun `thinking is its own item before the answer, and a signature-only block is not shown`() {
        val items = ThreadModel.build(
            listOf(
                ev("""{"type":"thinking","text":"Counting the solutions."}"""),
                ev("""{"type":"thinking","text":"   "}"""),
                ev("""{"type":"assistant_text","text":"54"}"""),
            ),
            emptyList(),
        )
        assertEquals(listOf("Thinking", "Assistant"), items.map { it::class.simpleName })
        assertEquals("Counting the solutions.", (items[0] as ThreadItem.Thinking).text)
    }

    @Test
    fun `only the newest thinking is shown`() {
        val items = ThreadModel.build(
            listOf(
                ev("""{"type":"thinking","text":"First thought."}"""),
                ev("""{"type":"assistant_text","text":"answer"}"""),
                ev("""{"type":"thinking","text":"Second thought."}"""),
                ev("""{"type":"assistant_text","text":"more"}"""),
            ),
            emptyList(),
        )
        assertEquals(listOf("Second thought."), items.filterIsInstance<ThreadItem.Thinking>().map { it.text })
        assertEquals(3, items.size)
    }

    @Test
    fun `a failed login offers to sign in to that account, the default one by name`() {
        val items = ThreadModel.build(
            listOf(
                ev("""{"type":"status","status":"error","detail":"Not signed in","action":"signin","account":"blooper"}"""),
                ev("""{"type":"status","status":"error","detail":"Not signed in","action":"signin"}"""),
                ev("""{"type":"status","status":"error","detail":"Something else"}"""),
            ),
            emptyList(),
        )
        assertEquals(listOf("blooper", "default", null), items.map { (it as ThreadItem.Notice).signIn })
    }

    @Test
    fun `a limit notice with action gemini offers Gemini, and nothing else does`() {
        val items = ThreadModel.build(
            listOf(
                ev("""{"type":"status","status":"error","detail":"Every Claude account is at its limit","action":"gemini"}"""),
                ev("""{"type":"status","status":"idle","detail":"Claude is at its limit","action":"gemini"}"""),
                ev("""{"type":"status","status":"error","detail":"Not signed in","action":"signin"}"""),
            ),
            emptyList(),
        )
        assertEquals(listOf("gemini", "gemini", null), items.map { (it as ThreadItem.Notice).continueOn })
        assertEquals(null, (items[0] as ThreadItem.Notice).signIn)
    }

    private val utc = java.time.ZoneId.of("UTC")
    private val now = java.time.Instant.parse("2026-12-10T02:00:00Z").toEpochMilli()

    @Test
    fun `a wait the chat moved away from is no longer red, offers nothing, and says so`() {
        val items = ThreadModel.build(
            listOf(
                ev("""{"type":"status","status":"error","detail":"Rate limit reached on every account. \"restart and continue\" will be sent automatically at 2026-12-10T04:43:36.985Z","action":"gemini"}"""),
                ev("""{"type":"status","status":"idle","detail":"Now on Gemini."}"""),
            ),
            emptyList(), now, utc,
        ).map { it as ThreadItem.Notice }
        assertEquals(false, items[0].error)
        assertEquals(null, items[0].continueOn)
        assertTrue(items[0].text, items[0].text.endsWith(" Not waited for: the chat moved to Gemini."))
        assertEquals("Now on Gemini.", items[1].text)
    }

    @Test
    fun `a Gemini quota wait is over once the chat is back on Claude, a plain wait without an offer too`() {
        val items = ThreadModel.build(
            listOf(
                ev("""{"type":"status","status":"error","detail":"Gemini's quota is used up. Waiting until Thu 06:00, then continuing automatically.","action":"claude"}"""),
                ev("""{"type":"status","status":"error","detail":"Rate limit reached. \"restart and continue\" will be sent automatically at 2026-12-10T04:43:36.985Z"}"""),
                ev("""{"type":"status","status":"idle","detail":"Back on Claude."}"""),
            ),
            emptyList(), now, utc,
        ).map { it as ThreadItem.Notice }
        assertTrue(items[0].text.endsWith("the chat moved to Claude."))
        assertEquals(false, items[1].error)
        assertTrue(items[1].text.endsWith("the chat moved to Claude."))
    }

    @Test
    fun `a wait after the move, and notices that promise nothing, are left as they are`() {
        val items = ThreadModel.build(
            listOf(
                ev("""{"type":"status","status":"error","detail":"Not signed in","action":"signin"}"""),
                ev("""{"type":"status","status":"idle","detail":"Now on Gemini."}"""),
                ev("""{"type":"status","status":"error","detail":"Gemini's quota is used up. Waiting until Thu 06:00, then continuing automatically.","action":"claude"}"""),
            ),
            emptyList(), now, utc,
        ).map { it as ThreadItem.Notice }
        assertEquals("Not signed in", items[0].text)
        assertEquals(true, items[0].error)
        assertEquals(true, items[2].error)
        assertEquals("claude", items[2].continueOn)
    }

    @Test
    fun `instants in a notice read as the phone's clock, the way resets do`() {
        assertEquals("sent today 04:43 — fine", ThreadModel.localTimes("sent at 2026-12-10T04:43:36.985Z — fine", now, utc))
        assertEquals("until tomorrow 11:00", ThreadModel.localTimes("until 2026-12-11T11:00:00Z", now, utc))
        assertEquals("tomorrow 11:00", ThreadModel.localTimes("2026-12-11T11:00:00Z", now, utc))
        assertEquals("Thu 28 Nov, 19:59", ThreadModel.localTimes("2024-11-28T19:59:00Z", now, utc))
        assertEquals("no time here", ThreadModel.localTimes("no time here", now, utc))
        val zoned = ThreadModel.localTimes("at 2026-12-10T04:43:36Z", now, java.time.ZoneId.of("Europe/Berlin"))
        assertEquals("today 05:43", zoned)
        val built = ThreadModel.build(listOf(ev("""{"type":"status","status":"error","detail":"retry at 2026-12-10T04:43:36.985Z"}""")), emptyList(), now, utc)
        assertEquals("retry today 04:43", (built.single() as ThreadItem.Notice).text)
    }

    @Test
    fun `a limit notice with action codex offers Codex, and codexSignin offers Codex's sign-in, not Claude's`() {
        val items = ThreadModel.build(
            listOf(
                ev("""{"type":"status","status":"error","detail":"Every Claude account is at its limit","action":"codex"}"""),
                ev("""{"type":"status","status":"error","detail":"Codex's login for work expired","action":"codexSignin","account":"work"}"""),
                ev("""{"type":"status","status":"error","detail":"Codex is signed out","action":"codexSignin"}"""),
                ev("""{"type":"status","status":"error","detail":"Codex is at its limit","action":"claude"}"""),
            ),
            emptyList(),
        ).map { it as ThreadItem.Notice }
        assertEquals(listOf("codex", null, null, "claude"), items.map { it.continueOn })
        assertEquals(listOf(null, "work", "default", null), items.map { it.codexSignIn })
        assertEquals("a Codex sign-in is not a Claude one", listOf<String?>(null, null, null, null), items.map { it.signIn })
    }

    @Test
    fun `a wait is over once the chat moved to Codex`() {
        val items = ThreadModel.build(
            listOf(
                ev("""{"type":"status","status":"error","detail":"Rate limit reached on every account. \"restart and continue\" will be sent automatically at 2026-12-10T04:43:36.985Z","action":"codex"}"""),
                ev("""{"type":"status","status":"idle","detail":"Now on Codex."}"""),
            ),
            emptyList(), now, utc,
        ).map { it as ThreadItem.Notice }
        assertEquals(false, items[0].error)
        assertEquals(null, items[0].continueOn)
        assertTrue(items[0].text, items[0].text.endsWith(" Not waited for: the chat moved to Codex."))
    }
}
