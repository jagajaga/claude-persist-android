package me.jagajaga.persist.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTextTest {
    private fun ev(type: String, agent: String? = null) = JsonObject(
        mapOf(
            "seq" to JsonPrimitive(1),
            "event" to JsonObject(
                buildMap {
                    put("type", JsonPrimitive(type))
                    if (agent != null) put("agent", JsonPrimitive(agent))
                },
            ),
        ),
    )

    /**
     * The link drops while a reply is being typed out. The finished reply
     * then arrives in the catch-up after reconnecting, not live, and the
     * half-typed copy must go: otherwise it sits under the real one.
     */
    @Test
    fun `a finished reply in the catch-up ends the text being typed`() {
        assertTrue(LiveText.typingEndedBy(listOf(ev("tool_use"), ev("assistant_text"))))
    }

    @Test
    fun `the end of the turn in the catch-up ends the text being typed`() {
        assertTrue(LiveText.typingEndedBy(listOf(ev("result"))))
    }

    @Test
    fun `a catch-up with no finished reply leaves the text being typed`() {
        assertFalse(LiveText.typingEndedBy(listOf(ev("tool_use"), ev("tool_result"))))
        assertFalse(LiveText.typingEndedBy(emptyList()))
    }

    @Test
    fun `an agent's reply does not end the main text being typed`() {
        assertFalse(LiveText.typingEndedBy(listOf(ev("assistant_text", agent = "a1"))))
    }

    @Test
    fun `thinking ends on any step of the main agent in the catch-up`() {
        assertTrue(LiveText.thinkingEndedBy(listOf(ev("tool_use"))))
        assertFalse(LiveText.thinkingEndedBy(listOf(ev("tool_use", agent = "a1"))))
        assertFalse(LiveText.thinkingEndedBy(listOf(ev("tool_result"))))
    }
}
