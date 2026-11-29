package me.jagajaga.persist.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.jagajaga.persist.net.GatewayException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BoardStoreTest {
    private val saved = HashMap<String, String>()
    private val files = object : BoardFiles {
        override fun read(name: String) = saved[name]
        override fun write(name: String, text: String) {
            saved[name] = text
        }
    }
    private val asked = mutableListOf<String>()
    private var clock = 1_000L
    private var answer: suspend (op: String, id: String) -> JsonElement? = { _, _ -> JsonNull }

    private fun TestScope.store() = BoardStore(
        request = { op, params ->
            val id = params.getValue("sessionId").jsonPrimitive.content
            asked += "$op $id"
            answer(op, id)
        },
        files = files,
        scope = CoroutineScope(coroutineContext),
        now = { clock },
    )

    private fun board(updatedAt: Long, note: String = "n", lastChange: Int = 0) = Board(note, updatedAt, lastChange = lastChange)
    private fun element(b: Board) = Json.encodeToJsonElement(Board.serializer(), b)
    private fun push(id: String, body: JsonElement): JsonObject = buildJsonObject { put("sessionId", id); put("board", body) }

    @Test
    fun `it follows one chat at a time, and only what is wanted at the end`() = runTest {
        val s = store()
        val a = s.follow("a")
        advanceUntilIdle()
        s.follow("b")
        s.unfollow(a) // the old page going, after the new one came
        advanceUntilIdle()
        assertEquals(listOf("watchBoard a", "unwatchBoard a", "watchBoard b"), asked)
    }

    @Test
    fun `a chat opened again over itself is still followed when the old screen goes`() = runTest {
        val s = store()
        val old = s.follow("a")
        advanceUntilIdle()
        val new = s.follow("a")
        s.unfollow(old)
        advanceUntilIdle()
        assertEquals(listOf("watchBoard a"), asked)
        s.unfollow(new)
        advanceUntilIdle()
        assertEquals("unwatchBoard a", asked.last())
    }

    @Test
    fun `a swipe away and back while the server is slow still ends followed`() = runTest {
        val slow = CompletableDeferred<Unit>()
        answer = { _, _ -> slow.await(); JsonNull }
        val s = store()
        val first = s.follow("a")
        testScheduler.runCurrent()
        s.unfollow(first)
        s.follow("a")
        slow.complete(Unit)
        advanceUntilIdle()
        assertEquals("watchBoard a", asked.last())
    }

    @Test
    fun `a new connection follows again, and one that gave no answer is asked again`() = runTest {
        val s = store()
        s.follow("a")
        advanceUntilIdle()
        answer = { _, _ -> error("no answer") }
        s.onConnected()
        testScheduler.runCurrent()
        assertEquals(2, asked.size)
        answer = { _, _ -> element(board(5)) }
        advanceTimeBy(5_001)
        testScheduler.runCurrent()
        assertEquals(5L, s.board("a").value?.updatedAt)
    }

    @Test
    fun `a server without boards is not asked over and over`() = runTest {
        answer = { _, _ -> throw GatewayException("Unknown op: watchBoard") }
        val s = store()
        s.follow("a")
        advanceUntilIdle()
        assertEquals(1, asked.size)
        assertTrue(s.unsupported.value)
        answer = { _, _ -> JsonNull }
        s.onConnected()
        assertFalse("it may have been updated since", s.unsupported.value)
    }

    @Test
    fun `an answer that was overtaken does not undo what was sent since`() = runTest {
        val s = store()
        answer = { _, id ->
            s.onPush(push(id, element(board(5, "newer"))))
            element(board(5, "older"))
        }
        s.follow("a")
        advanceUntilIdle()
        assertEquals("newer", s.board("a").value?.note)
    }

    @Test
    fun `the board is there offline, goes when the server says so, and survives one it cannot read`() = runTest {
        val s = store()
        s.onPush(push("a", element(board(5, "kept"))))
        assertEquals("kept", store().board("a").value?.note)
        s.onPush(push("a", buildJsonObject { put("tasks", "not a list") }))
        assertEquals("kept", s.board("a").value?.note)
        s.onPush(push("a", JsonNull))
        assertNull(s.board("a").value)
        assertNull(store().board("a").value)
    }

    @Test
    fun `since you looked starts when you left, and at now the first time`() = runTest {
        val s = store()
        s.onPush(push("a", element(board(5, lastChange = 7))))
        val look = s.opened("a")
        assertEquals(BoardSeen(7, 1_000), s.lookedAt("a", s.board("a").value!!))
        s.onPush(push("a", element(board(6, lastChange = 9))))
        assertEquals("while you read it stays where it was", 7, s.lookedAt("a", s.board("a").value!!).n)
        clock = 2_000
        s.left(look)
        assertFalse(s.isShown("a"))
        assertEquals("also after a restart", BoardSeen(9, 2_000), store().lookedAt("a", board(8, lastChange = 12)))
        assertEquals("numbered afresh", 1, store().lookedAt("a", board(9, lastChange = 1)).n)
    }

    @Test
    fun `an old page leaving does not hide that a new one is shown`() = runTest {
        val s = store()
        val a = s.opened("a")
        val b = s.opened("b")
        s.left(a)
        assertTrue(s.isShown("b"))
        s.opened("b")
        s.left(b)
        assertTrue("opened again over itself", s.isShown("b"))
    }

    @Test
    fun `passing over a board does not count as having looked`() = runTest {
        val s = store()
        s.onPush(push("a", element(board(5, lastChange = 7))))
        s.lookedAt("a", s.board("a").value!!)
        s.onPush(push("a", element(board(6, lastChange = 9))))
        val look = s.opened("a")
        clock += 999
        s.left(look)
        assertEquals(7, s.lookedAt("a", s.board("a").value!!).n)
    }

    @Test
    fun `each chat remembers its view`() = runTest {
        store().showTasks("a", true)
        assertEquals(setOf("a"), store().tasksView.value)
        store().showTasks("a", false)
        assertEquals(emptySet<String>(), store().tasksView.value)
    }

    @Test
    fun `a decision is answered once, unless the answer is given up or it is asked anew`() = runTest {
        val s = store()
        val q = BoardDecision("colour", "Which?", null, listOf("Red", "Blue"), askedAt = 1)
        val b = Board(decisions = listOf(q))
        assertEquals(1, s.waiting("a", b, s.answers.value))
        assertTrue(s.answer("a", q, "Red"))
        assertFalse("a second tap", s.answer("a", q, "Blue"))
        assertEquals(0, s.waiting("a", b, s.answers.value))
        assertTrue("another chat's question", s.answer("b", q, "Red"))
        s.withdraw("a", "colour")
        assertTrue(s.answer("a", q, "Blue"))
        assertTrue("asked anew", s.answer("a", q.copy(askedAt = 2), "Red"))
        assertFalse("answered already", s.answer("a", q.copy(askedAt = 3, answer = "Red"), "Blue"))
    }
}
