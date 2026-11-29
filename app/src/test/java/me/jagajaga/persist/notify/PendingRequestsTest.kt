package me.jagajaga.persist.notify

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingRequestsTest {
    @Test
    fun `the notification stays while anything in that chat still waits`() {
        val p = PendingRequests()
        p.asked("s", "r1")
        p.asked("s", "r2")
        assertFalse(p.answered("s", "r1"))
        assertTrue(p.answered("s", "r2"))
    }

    @Test
    fun `chats are counted apart`() {
        val p = PendingRequests()
        p.asked("a", "r")
        p.asked("b", "r")
        assertTrue(p.answered("a", "r"))
        assertFalse("b still waits", p.answered("b", "other"))
    }

    @Test
    fun `an answer to something never seen clears what is up`() {
        assertTrue(PendingRequests().answered("s", "unknown"))
    }

    @Test
    fun `opening the board settles its decisions but not a request in the chat`() {
        val p = PendingRequests()
        assertFalse("nothing known: leave what is there", p.boardSeen("a"))
        p.asked("a", "board:colour")
        assertTrue(p.boardSeen("a"))
        p.asked("a", "board:colour")
        p.asked("a", "r1")
        assertFalse(p.boardSeen("a"))
        assertTrue(p.answered("a", "r1"))
        p.asked("b", "r2")
        assertFalse(p.boardSeen("b"))
    }
}
