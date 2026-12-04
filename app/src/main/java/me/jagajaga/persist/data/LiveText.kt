package me.jagajaga.persist.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * When the text and thinking shown as they stream are over, judged from
 * stored events. Live events end them one at a time; a catch-up after
 * reconnecting brings the same events in a batch, and must end them too,
 * or a reply finished while the link was down stays half-typed under the
 * finished copy.
 */
object LiveText {
    private val TYPING_ENDS = setOf("assistant_text", "result")
    val THINKING_ENDS = setOf("thinking", "assistant_text", "tool_use", "result", "status")

    fun typingEndedBy(events: List<JsonObject>): Boolean =
        events.any { typeOf(it) in TYPING_ENDS && !isFromAgent(it) }

    fun thinkingEndedBy(events: List<JsonObject>): Boolean =
        events.any { typeOf(it) in THINKING_ENDS && !isFromAgent(it) }

    fun isFromAgent(event: JsonObject): Boolean =
        ((event["event"] as? JsonObject)?.get("agent") as? JsonPrimitive)?.contentOrNull != null

    private fun typeOf(event: JsonObject): String? =
        (event["event"] as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull
}
