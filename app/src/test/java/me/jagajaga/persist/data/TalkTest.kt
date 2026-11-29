package me.jagajaga.persist.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.jagajaga.persist.net.GatewayException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TalkTest {
    private fun reply(seq: Int, text: String = "r$seq") = TalkReply(seq, seq.toLong(), text)
    private fun out(id: String, failed: String? = null, answer: BoardAnswer? = null) =
        OutgoingMessage(id, "a", "text $id", 1, failed = failed, boardAnswer = answer)

    // ------------------------------------------------------------ the box

    @Test
    fun `the box goes from sending to working to a new reply to the last one`() {
        val none = TalkState(activity = ChatActivity())
        assertNull(TalkBox.of(none, -1, emptyList()))
        assertEquals(TalkBox.Sending(out("m")), TalkBox.of(none, -1, listOf(out("m"))))
        val asked = TalkState(asked = listOf(TalkMessage(4)), activity = ChatActivity(running = true))
        assertEquals(TalkBox.Waiting(TalkMessage(4), running = true), TalkBox.of(asked, -1, emptyList()))
        assertEquals("it stopped without one", TalkBox.Waiting(TalkMessage(4), running = false), TalkBox.of(asked.copy(activity = ChatActivity(agents = 3)), -1, emptyList()))
        val replied = TalkState(replies = listOf(reply(6)))
        assertEquals(TalkBox.Unread(1, reply(6)), TalkBox.of(replied, -1, emptyList()))
        assertEquals(TalkBox.Last(reply(6)), TalkBox.of(replied, 6, emptyList()))
    }

    @Test
    fun `several unread show the newest, and sending more does not hide them`() {
        val state = TalkState(listOf(reply(1), reply(5), reply(9)), listOf(TalkMessage(10)))
        assertEquals(TalkBox.Unread(2, reply(9)), TalkBox.of(state, 1, listOf(out("m"))))
    }

    @Test
    fun `a refused message comes before everything, a decision's answer is left to its card`() {
        val state = TalkState(listOf(reply(9)))
        assertEquals(TalkBox.NotSent(out("m", "gone")), TalkBox.of(state, 1, listOf(out("m", "gone"))))
        assertEquals(TalkBox.Last(reply(9)), TalkBox.of(state, 9, listOf(out("m", "gone", BoardAnswer("d", "Yes")))))
    }

    // ------------------------------------------------------------ words

    @Test
    fun `what is running is said in full`() {
        fun say(running: Boolean, agents: Int, background: Int = 0) = TalkWords.running(ChatActivity(running, agents, background))
        assertEquals("12 agents working", say(false, 12, 5))
        assertEquals("Main agent and 1 agent working", say(true, 1))
        assertEquals("Main agent working", say(true, 0))
        assertEquals("2 background tasks running", say(false, 0, 2))
        assertEquals("Nothing running", say(false, 0))
    }

    @Test
    fun `the preview reads as plain words`() {
        assertEquals("Done It is live. See the notes run one Row · State", TalkWords.preview("## Done\n\n**It is live.** See [the notes](http://x)\n- `run` one\n|---|---|\n| Row | State |"))
        assertEquals("2 * 3 is 6, not snake_case", TalkWords.preview("2 * 3 is 6, not snake_case"))
        assertEquals(300, TalkWords.preview("x".repeat(900)).length)
    }

    // ------------------------------------------------------------ the store

    private val saved = HashMap<String, String>()
    private val files = object : BoardFiles {
        override fun read(name: String) = saved[name]
        override fun write(name: String, text: String) {
            saved[name] = text
        }
    }
    private val since = mutableListOf<Int>()
    private var answer: () -> JsonElement? = { Json.encodeToJsonElement(TalkState.serializer(), TalkState()) }

    private fun TestScope.store() = TalkStore(
        request = { _, params -> since += params.getValue("sinceSeq").jsonPrimitive.content.toInt(); answer() },
        files = files,
        scope = CoroutineScope(coroutineContext),
    )

    private fun element(state: TalkState) = Json.encodeToJsonElement(TalkState.serializer(), state)
    private fun push(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    @Test
    fun `what was said before a chat was first seen here is not new, what comes after is`() = runTest {
        answer = { element(TalkState(listOf(reply(3), reply(8)))) }
        val s = store()
        s.onPush(push("""{"sessionId":"a","reply":{"seq":8},"asked":[]}"""))
        s.load("a")
        assertEquals(emptyList<TalkReply>(), s.state("a").value.unread(s.read.value["a"]))
        s.onPush(push("""{"sessionId":"a","reply":{"seq":12,"text":"hi"},"asked":[],"activity":{"agents":2}}"""))
        assertEquals(listOf(12), s.state("a").value.unread(s.read.value["a"]).map { it.seq })
        assertEquals(2, s.state("a").value.activity?.agents)
    }

    @Test
    fun `the first reply ever in a chat with none is new`() = runTest {
        val s = store()
        s.load("a")
        s.onPush(push("""{"sessionId":"a","reply":{"seq":2},"asked":[]}"""))
        assertEquals(1, s.state("a").value.unread(s.read.value["a"]).size)
    }

    @Test
    fun `catching up asks only for what is missing, and keeps replies and reading across a restart`() = runTest {
        answer = { element(TalkState(listOf(reply(3), reply(8)), activity = ChatActivity(agents = 4))) }
        store().load("a")
        val again = store()
        assertEquals("opens as it was, until the server answers", 4, again.state("a").value.activity?.agents)
        answer = { element(TalkState(listOf(reply(11)))) }
        again.load("a")
        assertEquals(listOf(-1, 8), since)
        assertEquals(listOf(3, 8, 11), again.state("a").value.replies.map { it.seq })
        assertEquals("missed while away", 1, again.state("a").value.unread(again.read.value["a"]).size)
    }

    @Test
    fun `an answer overtaken by a push adds replies but not the older moment`() = runTest {
        val s = store()
        answer = {
            s.onPush(push("""{"sessionId":"a","asked":[],"reply":{"seq":9},"activity":{"running":false}}"""))
            element(TalkState(listOf(reply(3)), listOf(TalkMessage(7)), ChatActivity(running = true)))
        }
        s.load("a")
        assertEquals(listOf(3, 9), s.state("a").value.replies.map { it.seq })
        assertEquals(emptyList<TalkMessage>(), s.state("a").value.asked)
        assertEquals(false, s.state("a").value.activity?.running)
    }

    @Test
    fun `what was running when you left is there when it opens again`() = runTest {
        val s = store()
        s.onPush(push("""{"sessionId":"a","asked":[],"activity":{"agents":1,"work":{"t":{"agents":1,"stages":{"Maps":1}}}}}"""))
        s.keep("a")
        assertEquals(mapOf("t" to TaskWork(agents = 1, stages = mapOf("Maps" to 1))), store().state("a").value.activity?.work)
    }

    @Test
    fun `reading never goes backwards`() = runTest {
        val s = store()
        s.markRead("a", 9)
        s.markRead("a", 3)
        assertEquals(9, store().read.value["a"])
    }

    @Test
    fun `an older server is asked once, and one that did not answer is asked again while wanted`() = runTest {
        answer = { throw GatewayException("Unknown op: talk") }
        val s = store()
        s.load("a")
        assertEquals(1, since.size)
        answer = { error("no answer") }
        var asks = 3
        s.load("a", stillWanted = { asks-- > 0 })
        assertEquals(4, since.size)
        assertTrue(s.state("a").value.replies.isEmpty())
    }
}
