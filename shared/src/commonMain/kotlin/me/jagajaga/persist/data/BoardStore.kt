package me.jagajaga.persist.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.jagajaga.persist.net.GatewayException
import java.util.concurrent.ConcurrentHashMap

/** Small files on the phone, by name. */
interface BoardFiles {
    fun read(name: String): String?
    fun write(name: String, text: String)
}

/**
 * The task boards: the last known one of each chat, the one being followed,
 * and what this phone has seen of them.
 *
 * Only the chat on screen is followed, and following its board does not
 * attach to the chat, so none of the chat's own stream is sent for it.
 */
class BoardStore(
    private val request: suspend (op: String, params: Map<String, JsonElement>) -> JsonElement?,
    private val files: BoardFiles,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    private val retryMs: Long = 5_000,
    /** The server now sends this chat's changes. */
    private val onFollowed: (String) -> Unit = {},
) {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val seenSerializer = MapSerializer(String.serializer(), BoardSeen.serializer())
    private val tasksSerializer = ListSerializer(String.serializer())

    private val boards = ConcurrentHashMap<String, MutableStateFlow<Board?>>()
    private var seen: Map<String, BoardSeen> = read(SEEN_FILE, seenSerializer) ?: emptyMap()

    private val _tasksView = MutableStateFlow(read(VIEW_FILE, tasksSerializer)?.toSet() ?: emptySet())
    /** The chats last looked at as tasks rather than as a chat. */
    val tasksView: StateFlow<Set<String>> = _tasksView

    private val _unsupported = MutableStateFlow(false)
    /** The server is too old to keep boards. */
    val unsupported: StateFlow<Boolean> = _unsupported

    fun board(sessionId: String): StateFlow<Board?> = flowFor(sessionId)

    @Synchronized
    fun showTasks(sessionId: String, tasks: Boolean) {
        _tasksView.value = if (tasks) _tasksView.value + sessionId else _tasksView.value - sessionId
        write(VIEW_FILE, tasksSerializer, _tasksView.value.toList())
    }

    // ---------------------------------------------------------------- following

    /**
     * One screen following one chat. Each screen has its own: opening a chat
     * again over itself (a tapped notification) shows the new screen before
     * the old one goes, and the old one must not take the new one's with it.
     */
    class Follow internal constructor(internal val sessionId: String)

    private val follows = java.util.concurrent.CopyOnWriteArrayList<Follow>()

    /** The newest screen's chat. */
    private val wanted: String? get() = follows.lastOrNull()?.sessionId

    /** What the server was last told to send on this connection. Only touched under [lock]. */
    private var watched: String? = null
        set(value) {
            field = value
            _following.value = value
        }
    private val _following = MutableStateFlow<String?>(null)
    /** The chat whose changes the server is sending. While the connection is down, the last one it was. */
    val following: StateFlow<String?> = _following

    private val lock = Mutex()
    private var retry: Job? = null

    /** Boards the server sent by itself since they were last asked for. */
    private val pushed = ConcurrentHashMap.newKeySet<String>()

    /** This chat is on screen: follow its board. */
    fun follow(sessionId: String): Follow {
        val follow = Follow(sessionId)
        follows += follow
        scope.launch { sync() }
        return follow
    }

    /** That screen went. */
    fun unfollow(follow: Follow) {
        follows -= follow
        scope.launch { sync() }
    }

    /** A new connection follows nothing yet. */
    suspend fun onConnected() {
        lock.withLock { watched = null }
        _unsupported.value = false
        sync()
    }

    /** One at a time and always towards what is wanted now, so a quick swipe there and back cannot end unfollowed. */
    private suspend fun sync(): Unit = lock.withLock {
        while (wanted != watched) {
            val want = wanted
            watched?.let { old ->
                runCatching { request("unwatchBoard", id(old)) }
                watched = null
            }
            if (want == null) continue
            pushed.remove(want)
            try {
                val answer = request("watchBoard", id(want))
                watched = want
                // One sent while this answer was on its way is at least as new.
                val snapshot = parse(answer)
                val held = flowFor(want).value
                val newer = snapshot != null && held != null && snapshot.updatedAt > held.updatedAt
                if (want !in pushed || newer) set(want, snapshot)
                onFollowed(want)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: GatewayException) {
                // Refused: a server without boards, or a chat that is gone. Asking again would not help.
                if (e.message.orEmpty().contains("unknown op", ignoreCase = true)) _unsupported.value = true
                return@withLock
            } catch (e: Exception) {
                // No answer. A new connection starts over; on one that stays up, ask again.
                if (retry?.isActive != true) retry = scope.launch { delay(retryMs); sync() }
                return@withLock
            }
        }
    }

    fun onPush(message: JsonObject) {
        val sessionId = (message["sessionId"] as? JsonPrimitive)?.contentOrNull ?: return
        val body = message["board"] ?: return
        val board = parse(body)
        if (board == null && body !is JsonNull) return // not one this version can read: keep the last
        pushed.add(sessionId)
        set(sessionId, board)
    }

    suspend fun agents(sessionId: String): List<BoardAgent> =
        json.decodeFromJsonElement(ListSerializer(BoardAgent.serializer()), request("boardAgents", id(sessionId))!!)

    // ---------------------------------------------------------------- what has been seen

    /** One look at one board, from when it came on screen. */
    class Look internal constructor(internal val sessionId: String, internal val at: Long)

    private val looks = java.util.concurrent.CopyOnWriteArrayList<Look>()

    /** True while this chat's board is what is on screen. */
    fun isShown(sessionId: String): Boolean = looks.lastOrNull()?.sessionId == sessionId

    /** The board came on screen. */
    fun opened(sessionId: String): Look = Look(sessionId, now()).also { looks += it }

    /**
     * Where "since you looked" starts. Never looked, or numbered afresh by the
     * server: from now on, rather than everything that ever happened.
     */
    @Synchronized
    fun lookedAt(sessionId: String, board: Board): BoardSeen {
        seen[sessionId]?.takeIf { it.n <= board.lastChange }?.let { return it }
        return remember(sessionId, board)
    }

    /**
     * The board left the screen: what was on it has been seen, unless it was
     * there too briefly to read. Swiping past it, or a screen about to be
     * replaced, must not clear what changed.
     */
    fun left(look: Look) {
        looks -= look
        if (now() - look.at < GLANCE_MS) return
        flowFor(look.sessionId).value?.let { remember(look.sessionId, it) }
    }

    @Synchronized
    private fun remember(sessionId: String, board: Board): BoardSeen {
        val mark = BoardSeen(board.lastChange, now())
        seen = seen + (sessionId to mark)
        write(SEEN_FILE, seenSerializer, seen)
        return mark
    }

    // ---------------------------------------------------------------- answers

    private val _answers = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Answers tapped here, until the server says the same: a second tap must not send a second answer. */
    val answers: StateFlow<Map<String, String>> = _answers

    /** True when this is the first answer to this very question, and so the one to send. */
    @Synchronized
    fun answer(sessionId: String, decision: BoardDecision, option: String): Boolean {
        val key = key(sessionId, decision)
        if (decision.answer != null || key in _answers.value) return false
        _answers.value = _answers.value + (key to option)
        return true
    }

    /** The answer was given up on before it was sent: the question is open again. */
    @Synchronized
    fun withdraw(sessionId: String, decisionId: String) {
        _answers.value = _answers.value.filterKeys { !it.startsWith("$sessionId/$decisionId/") }
    }

    /** The same id may be asked again later as another question; [BoardDecision.askedAt] tells them apart. */
    fun key(sessionId: String, decision: BoardDecision): String = "$sessionId/${decision.id}/${decision.askedAt}"

    fun waiting(sessionId: String, board: Board?, answered: Map<String, String>): Int =
        board?.decisions.orEmpty().count { it.answer == null && key(sessionId, it) !in answered }

    // ---------------------------------------------------------------- internals

    private fun id(sessionId: String) = mapOf<String, JsonElement>("sessionId" to JsonPrimitive(sessionId))

    private fun parse(body: JsonElement?): Board? =
        if (body == null || body is JsonNull) null else runCatching { json.decodeFromJsonElement(Board.serializer(), body) }.getOrNull()

    private fun flowFor(sessionId: String): MutableStateFlow<Board?> =
        boards.getOrPut(sessionId) { MutableStateFlow(read(fileName(sessionId), Board.serializer())) }

    private fun set(sessionId: String, board: Board?) {
        val flow = flowFor(sessionId)
        if (flow.value == board) return
        flow.value = board
        if (board != null) write(fileName(sessionId), Board.serializer(), board) else files.write(fileName(sessionId), "")
    }

    private fun fileName(sessionId: String) = "boards/$sessionId.json"

    private fun <T> read(name: String, serializer: kotlinx.serialization.KSerializer<T>): T? =
        runCatching { files.read(name)?.let { json.decodeFromString(serializer, it) } }.getOrNull()

    private fun <T> write(name: String, serializer: kotlinx.serialization.KSerializer<T>, value: T) =
        files.write(name, json.encodeToString(serializer, value))

    private companion object {
        const val GLANCE_MS = 1_000L
        const val SEEN_FILE = "board-seen.json"
        const val VIEW_FILE = "board-view.json"
    }
}
