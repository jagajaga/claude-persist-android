package me.jagajaga.persist.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.jagajaga.persist.net.GatewayException
import java.util.concurrent.ConcurrentHashMap

/** A message in a chat, by its event's number (TalkMessage in protocol.ts). */
@Serializable
data class TalkMessage(val seq: Int, val at: Long = 0, val text: String = "")

/** What the main agent said last in a turn, and the messages of yours it came after. */
@Serializable
data class TalkReply(val seq: Int, val at: Long = 0, val text: String = "", val prompts: List<TalkMessage> = emptyList())

/** What is running in a chat: the main agent, its agents, and background commands. */
@Serializable
data class ChatActivity(
    val running: Boolean = false,
    val agents: Int = 0,
    val background: Int = 0,
    val byTask: Map<String, Int> = emptyMap(),
    /** What is really running on each task; null from a server that only counts agents. */
    val work: Map<String, TaskWork>? = null,
) {
    val working: Boolean get() = running || agents > 0
}

@Serializable
data class TalkState(
    val replies: List<TalkReply> = emptyList(),
    /** Your messages with no reply yet. */
    val asked: List<TalkMessage> = emptyList(),
    /** Null until a server that reports it has. */
    val activity: ChatActivity? = null,
) {
    fun unread(read: Int?): List<TalkReply> = if (read == null) emptyList() else replies.filter { it.seq > read }
}

/** The one box above the board's composer. */
sealed interface TalkBox {
    /** The server refused a message of yours. */
    data class NotSent(val message: OutgoingMessage) : TalkBox
    data class Unread(val count: Int, val newest: TalkReply) : TalkBox
    data class Sending(val message: OutgoingMessage) : TalkBox
    /** [running]: the main agent is at work, so on it or about to be. */
    data class Waiting(val message: TalkMessage, val running: Boolean) : TalkBox
    data class Last(val reply: TalkReply) : TalkBox

    companion object {
        /**
         * What the box says: what needs you first. A reply not yet read stays
         * until it is, even if you send something else meanwhile. An answer to
         * a decision is shown on its own card until the chat has it.
         */
        fun of(state: TalkState, read: Int?, outgoing: List<OutgoingMessage>): TalkBox? {
            val mine = outgoing.filter { it.boardAnswer == null }
            mine.firstOrNull { it.failed != null }?.let { return NotSent(it) }
            val unread = state.unread(read)
            if (unread.isNotEmpty()) return Unread(unread.size, unread.last())
            mine.lastOrNull()?.let { return Sending(it) }
            state.asked.lastOrNull()?.let { return Waiting(it, state.activity?.running == true) }
            return state.replies.lastOrNull()?.let { Last(it) }
        }
    }
}

object TalkWords {
    /** What is running, in words. */
    fun running(a: ChatActivity): String {
        fun n(count: Int, one: String) = if (count == 1) "1 $one" else "$count ${one}s"
        return when {
            a.running && a.agents > 0 -> "Main agent and ${n(a.agents, "agent")} working"
            a.agents > 0 -> "${n(a.agents, "agent")} working"
            a.running -> "Main agent working"
            a.background > 0 -> "${n(a.background, "background task")} running"
            else -> "Nothing running"
        }
    }

    /** A reply's first words for the box, without the marks that format it. */
    fun preview(markdown: String): String = markdown.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("```") && !it.matches(Regex("""[|:\-\s]+""")) }
        .take(6)
        .map { line ->
            line.replace(Regex("""^(#{1,6}|>|[-*+]|\d+\.)\s+"""), "")
                .replace(Regex("""\[([^\]]+)]\([^)]+\)"""), "$1")
                .replace(Regex("""\*\*|__|`"""), "")
                .trim('|').replace(Regex("""\s*\|\s*"""), " · ").trim()
        }
        .joinToString(" ")
        .take(300)

    fun said(message: TalkMessage): String = message.text.ifBlank { "Attachment" }
}

/** What each chat's main agent and you last said, as the server tells whoever follows its board. */
class TalkStore(
    private val request: suspend (op: String, params: Map<String, JsonElement>) -> JsonElement?,
    private val files: BoardFiles,
    private val scope: CoroutineScope,
    private val retryMs: Long = 5_000,
) {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val readSerializer = MapSerializer(String.serializer(), Int.serializer())
    private val states = ConcurrentHashMap<String, MutableStateFlow<TalkState>>()

    /** Chats the server spoke of by itself since they were last asked for. */
    private val pushed = ConcurrentHashMap.newKeySet<String>()

    private val _read = MutableStateFlow(
        runCatching { files.read(READ_FILE)?.let { json.decodeFromString(readSerializer, it) } }.getOrNull() ?: emptyMap(),
    )
    /** The newest reply read in each chat, on this phone. */
    val read: StateFlow<Map<String, Int>> = _read

    fun state(sessionId: String): StateFlow<TalkState> = flowFor(sessionId)

    /** The server now sends this chat's changes: catch up on what came before. */
    suspend fun load(sessionId: String, stillWanted: () -> Boolean = { true }) {
        while (stillWanted()) {
            pushed.remove(sessionId)
            val since = flowFor(sessionId).value.replies.lastOrNull()?.seq ?: -1
            val answer = try {
                request("talk", mapOf("sessionId" to JsonPrimitive(sessionId), "sinceSeq" to JsonPrimitive(since)))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: GatewayException) {
                return // an older server, or a chat that is gone
            } catch (e: Exception) {
                delay(retryMs)
                continue
            }
            val fresh = runCatching { json.decodeFromJsonElement(TalkState.serializer(), answer!!) }.getOrNull() ?: return
            // The first time a chat is seen here, what it said before is not news.
            if (_read.value[sessionId] == null) markRead(sessionId, fresh.replies.lastOrNull()?.seq ?: -1)
            change(sessionId) { held ->
                val replies = merge(held.replies, fresh.replies)
                // Told of a change while this was on its way: what it says of the moment is older.
                if (sessionId in pushed) held.copy(replies = replies) else fresh.copy(replies = replies)
            }
            return
        }
    }

    fun onPush(message: JsonObject) {
        val sessionId = (message["sessionId"] as? JsonPrimitive)?.contentOrNull ?: return
        val asked = runCatching { json.decodeFromJsonElement(Push.serializer(), message) }.getOrNull() ?: return
        pushed.add(sessionId)
        change(sessionId) { it.copy(replies = merge(it.replies, listOfNotNull(asked.reply)), asked = asked.asked, activity = asked.activity ?: it.activity) }
    }

    /** Read up to here. Never backwards: an older reply looked at again does not make newer ones new. */
    @Synchronized
    fun markRead(sessionId: String, seq: Int) {
        if ((_read.value[sessionId] ?: Int.MIN_VALUE) >= seq) return
        _read.value = _read.value + (sessionId to seq)
        files.write(READ_FILE, json.encodeToString(readSerializer, _read.value))
    }

    private fun merge(held: List<TalkReply>, more: List<TalkReply>): List<TalkReply> =
        (held + more).associateBy { it.seq }.values.sortedBy { it.seq }.takeLast(KEEP)

    @Synchronized
    private fun change(sessionId: String, how: (TalkState) -> TalkState) {
        val flow = flowFor(sessionId)
        val next = how(flow.value)
        if (next == flow.value) return
        val words = next.replies != flow.value.replies || next.asked != flow.value.asked
        flow.value = next
        // What is running changes often: kept when you leave (see [keep]), not each time.
        if (words) write(sessionId, next)
    }

    /**
     * The board left the screen: keep what was running, so that it opens with
     * its rows where they were and only what has changed since moves.
     */
    fun keep(sessionId: String) = write(sessionId, flowFor(sessionId).value)

    private fun write(sessionId: String, state: TalkState) =
        files.write(fileName(sessionId), json.encodeToString(TalkState.serializer(), state))

    private fun flowFor(sessionId: String): MutableStateFlow<TalkState> = states.getOrPut(sessionId) {
        MutableStateFlow(runCatching { files.read(fileName(sessionId))?.let { json.decodeFromString(TalkState.serializer(), it) } }.getOrNull() ?: TalkState())
    }

    private fun fileName(sessionId: String) = "talk/$sessionId.json"

    @Serializable
    private data class Push(val reply: TalkReply? = null, val asked: List<TalkMessage> = emptyList(), val activity: ChatActivity? = null)

    private companion object {
        const val READ_FILE = "talk-read.json"
        const val KEEP = 20
    }
}
