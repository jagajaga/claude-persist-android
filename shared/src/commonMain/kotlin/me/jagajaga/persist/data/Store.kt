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
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.jagajaga.persist.net.DisconnectedException
import me.jagajaga.persist.net.GatewayClient
import me.jagajaga.persist.net.GatewayException
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * What the app knows, and how it stays in step with the server.
 *
 * Offline-first: everything shown comes from here, and here is filled from
 * disk before any network is involved, so the app opens on the last known
 * state instantly -- in a lift, on a plane, on two bars of 3G. The network
 * only ever adds to it.
 *
 * Every (re)connect does the same thing, in the same order: refresh the chat
 * list, replay each open chat from the first event not yet held, send
 * whatever is waiting in the outbox, and resubscribe to the feed. Because
 * replay is by sequence number and sends are idempotent, running that after
 * every one of a hundred reconnects is exactly as correct as running it once.
 */
class Store(
    private val gw: GatewayClient,
    private val dir: File,
    private val scope: CoroutineScope,
    /** Uploads over HTTPS, off the chat socket; null in tests, where the socket path is used. */
    private val http: me.jagajaga.persist.net.HttpUploader? = null,
) {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    private val _agents = MutableStateFlow<Map<String, List<ActiveAgent>>>(emptyMap())
    /** Each chat's working subagents, as the daemon last said. */
    val agents: StateFlow<Map<String, List<ActiveAgent>>> = _agents

    private val _usage = MutableStateFlow<UsageSnapshot?>(null)
    /** Plan limits, account-wide, live. */
    val usage: StateFlow<UsageSnapshot?> = _usage

    private val viewedSerializer = kotlinx.serialization.builtins.MapSerializer(String.serializer(), Long.serializer())
    private val viewedFile = File(dir, "viewed.json")
    private val _viewed = MutableStateFlow(
        runCatching { json.decodeFromString(viewedSerializer, viewedFile.readText()) }.getOrNull() ?: emptyMap(),
    )
    /** When each chat was last on screen here: newer activity is unread. */
    val viewed: StateFlow<Map<String, Long>> = _viewed


    private val _sessions = MutableStateFlow(readCached(SESSIONS_FILE, ListSerializer(SessionInfo.serializer())) ?: emptyList())
    val sessions: StateFlow<List<SessionInfo>> = _sessions

    private val logs = ConcurrentHashMap<String, SessionLog>()
    private val logFlows = ConcurrentHashMap<String, MutableStateFlow<List<JsonObject>>>()
    private val deltaFlows = ConcurrentHashMap<String, MutableStateFlow<String>>()

    private val outbox = Outbox(File(dir, "outbox.json"))
    private val _outgoing = MutableStateFlow(outbox.pending())
    /** Messages written here and not yet confirmed by the server. */
    val outgoing: StateFlow<List<OutgoingMessage>> = _outgoing

    /** Chats whose attach the daemon has answered: from then on every event of theirs arrives. */
    private val attached = ConcurrentHashMap.newKeySet<String>()

    /**
     * Chats on screen right now, kept attached across reconnects, and by how
     * many screens: one opened again over itself (a tapped notification) is on
     * two until the old one goes, which used to detach the new one.
     */
    private val open = OpenChats()

    @Volatile
    private var feedWanted = false
    private val _feed = MutableStateFlow(readCached(FEED_FILE, ListSerializer(FeedItem.serializer())) ?: emptyList())
    val feed: StateFlow<List<FeedItem>> = _feed

    private val flushLock = Mutex()
    private val saveJobs = ConcurrentHashMap<String, Job>()

    private val smallFiles = object : BoardFiles {
        override fun read(name: String) = File(dir, name).takeIf { it.exists() }?.readText()
        override fun write(name: String, text: String) = saveText(name) { text }
    }

    /** What each chat's main agent and you last said, for its board. */
    val talk = TalkStore(request = { op, params -> gw.request(op, params) }, files = smallFiles, scope = scope)

    /** Each chat's task board. */
    val boards: BoardStore = BoardStore(
        request = { op, params -> gw.request(op, params) },
        files = smallFiles,
        scope = scope,
        onFollowed = { id -> scope.launch { runCatching { talk.load(id, stillWanted = { boards.following.value == id }) } } },
    )

    /** The connection to the server. */
    val connection: StateFlow<me.jagajaga.persist.net.ConnectionState> = gw.state

    init {
        scope.launch { gw.connected.collect { onConnected() } }
        scope.launch { gw.pushes.collect { onPush(it) } }
    }

    // ---------------------------------------------------------------- sync

    private suspend fun onConnected() {
        // A new connection carries no attachments until each chat re-attaches.
        attached.clear()
        runCatching { refreshSessions() }
        refreshClaudeAccounts()
        // Gemini's status and, when signed in, its models: chats and pills name them.
        runCatching { refreshGemini() }
        runCatching { refreshCodex() }
        runCatching { _usage.value = json.decodeFromJsonElement(UsageSnapshot.serializer(), gw.request("listRateLimits")!!) }
        for (id in open.ids()) runCatching { attach(id) }
        runCatching { boards.onConnected() }
        flushOutbox()
        if (feedWanted) runCatching { subscribeFeed() }
    }

    suspend fun refreshSessions() {
        val result = gw.request("listSessions") ?: return
        val list = json.decodeFromJsonElement(ListSerializer(SessionInfo.serializer()), result)
        _sessions.value = list.sortedByDescending { it.lastActivityAt }
        save(SESSIONS_FILE, ListSerializer(SessionInfo.serializer()), _sessions.value)
    }

    private fun onPush(message: JsonObject) {
        when (message["kind"]?.jsonPrimitive?.contentOrNull) {
            "event" -> {
                val sessionId = message["sessionId"]?.jsonPrimitive?.contentOrNull ?: return
                val event = message["event"] as? JsonObject ?: return
                _incoming.tryEmit(sessionId to event)
                // A chat not on screen hears only the feed's share of its events;
                // merging those would leave holes that the next replay skips over.
                if (logFor(sessionId).mergeLive(event, attached = sessionId in attached)) publish(sessionId)
                val type = typeOf(event)
                if (type == "assistant_text") deltaFor(sessionId).value = ""
                // The finished block, an answer, a tool call or the end of the turn: live thinking is over.
                if (type in LiveText.THINKING_ENDS && !LiveText.isFromAgent(event)) thinkingFor(sessionId).value = ""
                if (type == "user_message") {
                    // The server has it: whatever the outbox still holds for it is done.
                    clientIdOf(event)?.let { confirmSent(it) }
                }
                if (feedWanted && type in FEED_TYPES) {
                    val title = _sessions.value.firstOrNull { it.id == sessionId }?.title ?: ""
                    _feed.value = (listOf(FeedItem(sessionId, title, event)) + _feed.value).take(FEED_KEEP)
                    save(FEED_FILE, ListSerializer(FeedItem.serializer()), _feed.value)
                }
            }
            "delta" -> {
                val sessionId = message["sessionId"]?.jsonPrimitive?.contentOrNull ?: return
                val text = message["text"]?.jsonPrimitive?.contentOrNull ?: return
                thinkingFor(sessionId).value = ""
                deltaFor(sessionId).value += text
            }
            "thinking_delta" -> {
                val sessionId = message["sessionId"]?.jsonPrimitive?.contentOrNull ?: return
                val text = message["text"]?.jsonPrimitive?.contentOrNull ?: return
                thinkingFor(sessionId).value += text
            }
            "sessions_changed" -> scope.launch { runCatching { refreshSessions() } }
            "agents" -> {
                val sessionId = message["sessionId"]?.jsonPrimitive?.contentOrNull ?: return
                val list = runCatching { json.decodeFromJsonElement(ListSerializer(ActiveAgent.serializer()), message["agents"]!!) }.getOrNull() ?: return
                _agents.value = _agents.value + (sessionId to list)
            }
            "board" -> boards.onPush(message)
            "talk" -> talk.onPush(message)
            "rateLimits" -> runCatching { _usage.value = json.decodeFromJsonElement(UsageSnapshot.serializer(), message["usage"]!!) }
            "accounts" -> runCatching { _accounts.value = json.decodeFromJsonElement(ListSerializer(AccountInfo.serializer()), message["accounts"]!!) }
            "geminiAccounts" -> geminiAccountsFromPush(json, message)?.let { _geminiAccounts.value = it }
            "codexAccounts" -> codexAccountsFromPush(json, message)?.let { _codexAccounts.value = it }
        }
    }

    // ---------------------------------------------------------------- chats

    private val _tabs = MutableStateFlow(readCached("tabs.json", ListSerializer(String.serializer())) ?: emptyList())
    /** The chats you have open as tabs, in the order you opened them. */
    val tabs: StateFlow<List<String>> = _tabs

    /** Tabs closed in this run, latest last, with where each was: what Cmd+Shift+T brings back. */
    private val closedTabs = ArrayDeque<Pair<String, Int>>()

    fun tabClosed(id: String, at: Int) {
        closedTabs.removeAll { it.first == id }
        closedTabs.addLast(id to at)
        while (closedTabs.size > 25) closedTabs.removeFirst()
    }

    /** The last tab closed whose chat still exists, taken off the list. */
    fun reopenTab(): Pair<String, Int>? {
        val known = sessions.value.map { it.id }.toSet()
        while (closedTabs.isNotEmpty()) {
            val last = closedTabs.removeLast()
            if (known.isEmpty() || last.first in known) return last
        }
        return null
    }

    fun setTabs(ids: List<String>) {
        _tabs.value = ids
        save("tabs.json", ListSerializer(String.serializer()), ids)
    }

    fun markViewed(sessionId: String) {
        _viewed.value = _viewed.value + (sessionId to System.currentTimeMillis())
        save("viewed.json", viewedSerializer, _viewed.value)
    }

    suspend fun rename(sessionId: String, title: String) {
        gw.request("renameSession", mapOf("sessionId" to JsonPrimitive(sessionId), "title" to JsonPrimitive(title)))
        refreshSessions()
    }

    suspend fun delete(sessionId: String) {
        gw.request("deleteSession", mapOf("sessionId" to JsonPrimitive(sessionId)))
        refreshSessions()
    }

    suspend fun stopAgent(sessionId: String, taskId: String) {
        gw.request("stopAgent", mapOf("sessionId" to JsonPrimitive(sessionId), "taskId" to JsonPrimitive(taskId)))
    }

    fun events(sessionId: String): StateFlow<List<JsonObject>> = flowFor(sessionId)
    fun streaming(sessionId: String): StateFlow<String> = deltaFor(sessionId)

    /** Claude's thinking as it streams, until its finished block lands. */
    fun thinking(sessionId: String): StateFlow<String> = thinkingFor(sessionId)

    /**
     * Scroll-back: the page before the oldest event held. Returns whether
     * there is still more before that.
     */
    suspend fun loadEarlier(sessionId: String): Boolean {
        val log = logFor(sessionId)
        if (!log.hasEarlier) return false
        val result = gw.request(
            "history",
            mapOf(
                "sessionId" to JsonPrimitive(sessionId),
                "beforeSeq" to JsonPrimitive(log.firstSeq),
                "limit" to JsonPrimitive(HISTORY_PAGE),
            ),
            timeoutMs = 20_000,
            waitForConnectionMs = 10_000,
        ) ?: return log.hasEarlier
        val page = json.decodeFromJsonElement(AttachResult.serializer(), result)
        if (log.merge(page.events)) publish(sessionId)
        return log.hasEarlier
    }

    /** A chat came on screen: attach, and stay attached across reconnects. */
    fun openChat(sessionId: String) {
        open.opened(sessionId)
        markViewed(sessionId)
        scope.launch { runCatching { attach(sessionId) } }
    }

    fun closeChat(sessionId: String) {
        markViewed(sessionId)
        if (!open.closed(sessionId)) return
        attached.remove(sessionId)
        scope.launch { runCatching { gw.request("detach", mapOf("sessionId" to JsonPrimitive(sessionId))) } }
    }

    private suspend fun attach(sessionId: String) {
        val log = logFor(sessionId)
        val result = gw.request(
            "attach",
            mapOf(
                "sessionId" to JsonPrimitive(sessionId),
                "sinceSeq" to JsonPrimitive(log.resumeFrom),
                "limit" to JsonPrimitive(REPLAY_LIMIT),
            ),
        ) ?: return
        val reply = json.decodeFromJsonElement(AttachResult.serializer(), result)
        if (log.applyReplay(reply.events, skippedSome = reply.hasEarlier)) publish(sessionId)
        // What finished while the link was down arrives here, not live: end the half-typed copies too.
        if (LiveText.typingEndedBy(reply.events)) deltaFor(sessionId).value = ""
        if (LiveText.thinkingEndedBy(reply.events)) thinkingFor(sessionId).value = ""
        if (sessionId in open) attached.add(sessionId)
        reply.info?.let { info ->
            _sessions.value = _sessions.value.map { if (it.id == info.id) info else it }
        }
        // Anything the server now holds needs no resending.
        reply.events.mapNotNull { clientIdOf(it) }.forEach { confirmSent(it) }
    }

    /** A new chat carrying on from this one: same folder and settings, its history shown; the original is untouched. */
    suspend fun fork(sessionId: String): SessionInfo {
        val info = json.decodeFromJsonElement(SessionInfo.serializer(), gw.request("forkSession", mapOf("sessionId" to JsonPrimitive(sessionId)))!!)
        _sessions.value = listOf(info) + _sessions.value.filter { it.id != info.id }
        return info
    }

    /** [engine] "gemini" or "codex" starts it there; null leaves it to the server (Claude), as older servers expect. */
    suspend fun createSession(cwd: String, title: String?, engine: String? = null): SessionInfo {
        val params = buildMap<String, JsonElement> {
            put("cwd", JsonPrimitive(cwd))
            if (!title.isNullOrBlank()) put("title", JsonPrimitive(title))
            if (engine != null) put("engine", JsonPrimitive(engine))
        }
        val info = json.decodeFromJsonElement(SessionInfo.serializer(), gw.request("createSession", params)!!)
        _sessions.value = listOf(info) + _sessions.value.filter { it.id != info.id }
        return info
    }

    suspend fun interrupt(sessionId: String) {
        gw.request("interrupt", mapOf("sessionId" to JsonPrimitive(sessionId)))
    }

    suspend fun answerPermission(sessionId: String, requestId: String, allow: Boolean, answers: Map<String, String>? = null) {
        val params = buildMap<String, JsonElement> {
            put("sessionId", JsonPrimitive(sessionId))
            put("requestId", JsonPrimitive(requestId))
            put("allow", JsonPrimitive(allow))
            if (answers != null) put("answers", JsonObject(answers.mapValues { JsonPrimitive(it.value) }))
        }
        gw.request("permission", params)
    }

    // ---------------------------------------------------------------- sending

    /** Queue a message; it is on disk before this returns, and goes out when it can. */
    fun send(sessionId: String, text: String, images: List<OutgoingImage> = emptyList(), files: List<OutgoingFile> = emptyList()) {
        outbox.add(sessionId, text, images, files)
        _outgoing.value = outbox.pending()
        scope.launch { flushOutbox() }
    }

    fun sendAll(ids: List<String>, text: String, images: List<OutgoingImage>, files: List<OutgoingFile>) {
        // Queue every reference before a fast acknowledgement can remove a shared attachment.
        synchronized(outbox) {
            for (id in ids.distinct()) outbox.add(id, text,
                images.map { it.copy(uploadId = java.util.UUID.randomUUID().toString()) },
                files.map { it.copy(uploadId = java.util.UUID.randomUUID().toString()) })
        }
        _outgoing.value = outbox.pending()
        scope.launch { flushOutbox() }
    }

    /** Answer a board decision: an ordinary message, which the server also marks as the answer. */
    fun answerDecision(sessionId: String, decision: BoardDecision, option: String) {
        // Asked of the outbox too, which remembers across a restart of the app.
        if (outbox.pendingFor(sessionId).any { it.boardAnswer?.decisionId == decision.id }) return
        if (!boards.answer(sessionId, decision, option)) return
        outbox.add(sessionId, BoardWords.answer(decision, option), boardAnswer = BoardAnswer(decision.id, option))
        _outgoing.value = outbox.pending()
        scope.launch { flushOutbox() }
    }

    /** One agent's events after [sinceSeq]. */
    suspend fun agentLog(sessionId: String, agentId: String, sinceSeq: Int): AgentLog = json.decodeFromJsonElement(
        AgentLog.serializer(),
        gw.request("agentLog", mapOf("sessionId" to JsonPrimitive(sessionId), "agentId" to JsonPrimitive(agentId), "sinceSeq" to JsonPrimitive(sinceSeq)))!!,
    )

    /** The chat as it was around event [seq], for "Show in chat"; empty when it no longer goes back that far. */
    suspend fun around(sessionId: String, seq: Int): List<JsonObject> {
        val result = gw.request(
            "history",
            mapOf(
                "sessionId" to JsonPrimitive(sessionId),
                "beforeSeq" to JsonPrimitive(seq + MOMENT_AFTER),
                "limit" to JsonPrimitive(HISTORY_PAGE),
            ),
            timeoutMs = 20_000,
            waitForConnectionMs = 10_000,
        ) ?: return emptyList()
        return json.decodeFromJsonElement(AttachResult.serializer(), result).events
    }

    private fun confirmSent(clientMessageId: String) {
        outbox.confirm(clientMessageId)
        _outgoing.value = outbox.pending()
    }

    /**
     * Send everything waiting, oldest first, stopping at the first sign the
     * link is down -- the next connect starts over from the same place.
     */
    /** What the queue is doing, for the banner: trying now, and how the last try went. */
    data class SendStatus(
        val trying: Boolean = false,
        val lastTryAt: Long = 0,
        val lastError: String? = null,
        /** The server turned the upload away for want of a sign-in: signing in again is the fix, not waiting. */
        val signedOut: Boolean = false,
    )

    private val _sendStatus = MutableStateFlow(SendStatus())
    val sendStatus: StateFlow<SendStatus> = _sendStatus

    /** The banner's "Send now": try everything waiting at once, whatever the retry schedule says. */
    fun sendNow() {
        retryJob?.cancel()
        retryStep = 0
        outbox.pending().filter { it.failed != null }.forEach { outbox.retry(it.clientMessageId) }
        _outgoing.value = outbox.pending()
        scope.launch { flushOutbox() }
    }

    suspend fun flushOutbox() {
        _sendStatus.value = _sendStatus.value.copy(trying = true)
        // Nothing thrown here may vanish with its coroutine: whatever stops a
        // send is shown in the banner, and the queue is tried again.
        val error = runCatching { flushQueue() }.exceptionOrNull()
        if (error is kotlinx.coroutines.CancellationException) throw error
        _sendStatus.value = SendStatus(trying = false, lastTryAt = System.currentTimeMillis(), lastError = error?.let { describe(it) } ?: lastSendError, signedOut = error is me.jagajaga.persist.net.NeedsLoginException || lastSendSignedOut)
        if (error != null) scheduleRetry()
    }

    /** The last per-message failure of a flush, for the banner. */
    @Volatile
    private var lastSendError: String? = null

    @Volatile
    private var lastSendSignedOut = false

    private fun describe(e: Throwable): String = (e.message ?: e.javaClass.simpleName).take(160)

    private suspend fun flushQueue() = flushLock.withLock {
        lastSendError = null
        lastSendSignedOut = false
        // Chats with a message that did not go: their later messages wait
        // behind it, so a chat never receives them out of order. Other chats
        // are not held up by it.
        val heldBack = mutableSetOf<String>()
        var tryAgain = false
        for (message in outbox.pending()) {
            if (message.sessionId in heldBack) continue
            if (message.failed != null) {
                heldBack += message.sessionId
                continue
            }
            outbox.attempted(message.clientMessageId)
            try {
                val ready = uploadAttachments(message)
                // A big message gets the time it needs; an 8 MB one got 20 s and never made it.
                gw.request("sendMessage", sendParams(ready), timeoutMs = 30_000 + sendSize(ready) / 20)
                confirmSent(message.clientMessageId)
                retryStep = 0
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: DisconnectedException) {
                // No link at all: everything waits for the next connect.
                lastSendError = describe(e)
                tryAgain = true
                break
            } catch (e: GatewayException) {
                // Refused outright (the chat was deleted, a file too big). Kept
                // and shown as not sent, with Retry and Discard -- never dropped.
                outbox.fail(message.clientMessageId, e.message ?: "refused")
                lastSendError = describe(e)
                heldBack += message.sessionId
            } catch (e: Exception) {
                // An answer lost, an upload stalled: sending again is safe, the
                // server records a message id once. Again shortly.
                lastSendError = describe(e)
                if (e is me.jagajaga.persist.net.NeedsLoginException) lastSendSignedOut = true
                heldBack += message.sessionId
                tryAgain = true
            }
        }
        _outgoing.value = outbox.pending()
        if (tryAgain) scheduleRetry()
    }

    /**
     * Messages still waiting are tried again by themselves -- 3 s, 10 s, 30 s,
     * then every minute -- not only when the link reconnects or you send
     * something else. That was the stuck queue: an answer lost on a link that
     * stayed up left everything waiting for an event that never came.
     */
    private var retryStep = 0
    private var retryJob: Job? = null

    private fun scheduleRetry() {
        if (retryJob?.isActive == true) return
        val wait = RETRY_STEPS_MS[minOf(retryStep, RETRY_STEPS_MS.size - 1)]
        retryStep++
        retryJob = scope.launch {
            delay(wait)
            retryJob = null
            if (outbox.pending().any { it.failed == null }) flushOutbox()
        }
    }

    /** Try a refused message again, now. */
    fun retry(clientMessageId: String) {
        outbox.retry(clientMessageId)
        _outgoing.value = outbox.pending()
        retryStep = 0
        scope.launch { flushOutbox() }
    }

    /** Give up on a message that will not go. */
    fun discard(clientMessageId: String) {
        outbox.pending().firstOrNull { it.clientMessageId == clientMessageId }?.let { m ->
            m.boardAnswer?.let { boards.withdraw(m.sessionId, it.decisionId) }
        }
        outbox.discard(clientMessageId)
        _outgoing.value = outbox.pending()
        scope.launch { flushOutbox() }
    }

    private fun sendSize(message: OutgoingMessage): Long =
        message.text.length.toLong() + message.images.sumOf { image -> if (image.uploadedPath != null) 0L else image.base64.length.toLong() }

    /**
     * Put every file of [message] on the server, resuming each from wherever
     * the server says it got to; returns the message with every path filled.
     */
    private suspend fun uploadAttachments(message: OutgoingMessage): OutgoingMessage {
        var current = message
        // Photos go up in resumable chunks too, and are then sent by path: inline,
        // four of them were one request too big to finish on a phone link.
        for (image in message.images) {
            if (image.uploadedPath != null) continue
            val local = image.localPath?.let(::File) ?: File(outgoingFilesDir, "${image.uploadId}-${image.name.replace('/', '_')}")
            if (!local.exists()) {
                // Its copy is gone (storage cleared) and there are no inline bytes: send the rest.
                if (image.base64.isEmpty()) continue
                local.writeBytes(java.util.Base64.getMimeDecoder().decode(image.base64))
            }
            val path = uploadFile(message.sessionId, OutgoingFile(image.name, local.path, local.length(), image.uploadId))
            outbox.imageUploaded(message.clientMessageId, image.uploadId, path)
            if (image.localPath == null) local.delete()
            current = current.copy(images = current.images.map { if (it.uploadId == image.uploadId) it.copy(uploadedPath = path, base64 = "") else it })
        }
        for (file in message.files) {
            if (file.uploadedPath != null) continue
            // Its copy is gone (storage cleared): send the rest rather than block the queue forever.
            if (!File(file.localPath).exists()) continue
            val path = uploadFile(message.sessionId, file)
            outbox.fileUploaded(message.clientMessageId, file.uploadId, path)
            current = current.copy(files = current.files.map { if (it.uploadId == file.uploadId) it.copy(uploadedPath = path) else it })
        }
        return current
    }

    /** False once a server has said it has no HTTP upload route, so the socket is used instead. */
    @Volatile
    private var httpUploads = true

    private suspend fun uploadFile(sessionId: String, file: OutgoingFile): String {
        val uploader = http
        if (uploader != null && httpUploads) {
            try {
                return uploadOverHttp(uploader, sessionId, file)
            } catch (e: me.jagajaga.persist.net.UploadRouteMissing) {
                httpUploads = false // an older daemon: fall back below
            }
        }
        return uploadOverSocket(sessionId, file)
    }

    /** Raw bytes, 4 MB a request, resuming from whatever the server says it holds. */
    private suspend fun uploadOverHttp(uploader: me.jagajaga.persist.net.HttpUploader, sessionId: String, file: OutgoingFile): String {
        val local = File(file.localPath)
        val size = local.length()
        var offset = 0L
        var stalls = 0
        java.io.RandomAccessFile(local, "r").use { raf ->
            while (true) {
                val length = minOf(HTTP_CHUNK.toLong(), size - offset).toInt().coerceAtLeast(0)
                val bytes = ByteArray(length)
                raf.seek(offset)
                raf.readFully(bytes)
                val answer = uploader.put(sessionId, file.uploadId, file.name, offset, bytes, done = offset + length >= size)
                answer.path?.let { return it }
                if (answer.received <= offset) stalls++ else stalls = 0
                if (stalls > 3) throw IllegalStateException("upload of ${file.name} is not moving")
                offset = answer.received
            }
        }
    }

    private suspend fun uploadOverSocket(sessionId: String, file: OutgoingFile): String {
        val local = File(file.localPath)
        val size = local.length()
        var offset = 0L
        var stalls = 0
        java.io.RandomAccessFile(local, "r").use { raf ->
            while (true) {
                val length = minOf(UPLOAD_CHUNK.toLong(), size - offset).toInt().coerceAtLeast(0)
                val bytes = ByteArray(length)
                raf.seek(offset)
                raf.readFully(bytes)
                val done = offset + length >= size
                val answer = gw.request(
                    "uploadChunk",
                    mapOf(
                        "sessionId" to JsonPrimitive(sessionId),
                        "uploadId" to JsonPrimitive(file.uploadId),
                        "name" to JsonPrimitive(file.name),
                        "offset" to JsonPrimitive(offset),
                        "data" to JsonPrimitive(java.util.Base64.getEncoder().encodeToString(bytes)),
                        "done" to JsonPrimitive(done),
                    ),
                    timeoutMs = 60_000,
                )?.jsonObject ?: throw IllegalStateException("no answer to an upload")
                answer["path"]?.jsonPrimitive?.contentOrNull?.let { return it }
                val received = answer["received"]?.jsonPrimitive?.longOrNull ?: throw IllegalStateException("bad upload answer")
                // The server says where to continue: after this chunk, or back
                // where it actually got to if an earlier one was lost.
                if (received <= offset) stalls++ else stalls = 0
                // Not a refusal, so not a GatewayException (which drops the message): tried again on the next connect.
                if (stalls > 3) throw IllegalStateException("upload of ${file.name} is not moving")
                offset = received
            }
        }
    }

    private fun sendParams(message: OutgoingMessage): Map<String, JsonElement> = buildMap {
        put("sessionId", JsonPrimitive(message.sessionId))
        put("text", JsonPrimitive(message.text))
        put("clientMessageId", JsonPrimitive(message.clientMessageId))
        val attachments = message.images.filter { it.uploadedPath != null || it.base64.isNotEmpty() }.map { image ->
            buildJsonObject {
                put("kind", "image")
                put("name", image.name)
                put("mediaType", image.mediaType)
                // By path once uploaded (the daemon reads it from its uploads); inline otherwise.
                val uploaded = image.uploadedPath
                if (uploaded != null) put("path", uploaded) else put("data", image.base64)
            }
        } + message.files.mapNotNull { file ->
            file.uploadedPath?.let { path -> buildJsonObject { put("kind", "file"); put("path", path) } }
        }
        if (attachments.isNotEmpty()) put("attachments", JsonArray(attachments))
        message.boardAnswer?.let { answer ->
            put("boardAnswer", buildJsonObject { put("decisionId", answer.decisionId); put("option", answer.option) })
        }
    }

    /** Where a picked file is copied before it is sent; the outbox points here. */
    val outgoingFilesDir: File get() = File(dir, "outgoing-files").apply { mkdirs() }

    // ---------------------------------------------------------------- model, effort, account

    private val _models = MutableStateFlow<List<ModelDescriptor>>(emptyList())
    val models: StateFlow<List<ModelDescriptor>> = _models
    private val _accounts = MutableStateFlow<List<AccountInfo>>(emptyList())
    val accounts: StateFlow<List<AccountInfo>> = _accounts

    private suspend fun refreshClaudeAccounts() {
        runCatching {
            _accounts.value = json.decodeFromJsonElement(ListSerializer(AccountInfo.serializer()), gw.request("listAccounts", waitForConnectionMs = 5_000)!!)
        }
    }

    /** What the model menu needs; called when it opens. */
    suspend fun refreshOptions() {
        runCatching {
            _models.value = json.decodeFromJsonElement(ListSerializer(ModelDescriptor.serializer()), gw.request("listModels", waitForConnectionMs = 5_000)!!)
        }
        refreshClaudeAccounts()
        refreshGemini()
        refreshCodex()
    }

    // ---------------------------------------------------------------- Gemini (Antigravity)

    private val _gemini = MutableStateFlow<GeminiStatus?>(null)
    /** Antigravity on the server; null until known, and on a server without Gemini. */
    val gemini: StateFlow<GeminiStatus?> = _gemini
    private val _geminiAccounts = MutableStateFlow<List<GeminiAccountInfo>>(emptyList())
    /** Known Google/Antigravity accounts; empty on servers older than multi-account Gemini. */
    val geminiAccounts: StateFlow<List<GeminiAccountInfo>> = _geminiAccounts
    /** Kept on disk, so a Gemini chat's model is named from the first frame, before the server answers. */
    private val _geminiModels = MutableStateFlow(readCached(GEMINI_MODELS_FILE, ListSerializer(EngineModel.serializer())) ?: emptyList())
    val geminiModels: StateFlow<List<EngineModel>> = _geminiModels

    /**
     * Gemini's status, accounts, and models when signed in. A server without
     * the ops refuses them ("Unknown op"): Gemini is then simply not there, and
     * every Gemini control stays hidden. Older servers lacking `listGeminiAccounts`
     * leave `geminiAccounts` empty while keeping `geminiStatus` working.
     */
    suspend fun refreshGemini() {
        try {
            val status = json.decodeFromJsonElement(GeminiStatus.serializer(), gw.request("geminiStatus", waitForConnectionMs = 5_000)!!)
            _gemini.value = status
        } catch (e: GatewayException) {
            _gemini.value = null
            _geminiAccounts.value = emptyList()
            return
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return
        }
        runCatching {
            _geminiAccounts.value = json.decodeFromJsonElement(ListSerializer(GeminiAccountInfo.serializer()), gw.request("listGeminiAccounts", waitForConnectionMs = 5_000)!!)
        }
        if (_gemini.value?.signedIn == true || _geminiAccounts.value.any { it.signedIn }) runCatching {
            val models = json.decodeFromJsonElement(ListSerializer(EngineModel.serializer()), gw.request("listGeminiModels", waitForConnectionMs = 5_000)!!)
            _geminiModels.value = models
            save(GEMINI_MODELS_FILE, ListSerializer(EngineModel.serializer()), models)
        }
    }

    /** Move a chat to the other engine; its next turn runs there. */
    suspend fun setSessionEngine(sessionId: String, engine: String) {
        val result = gw.request("setSessionEngine", mapOf("sessionId" to JsonPrimitive(sessionId), "engine" to JsonPrimitive(engine)))
        result?.let { r ->
            runCatching { json.decodeFromJsonElement(SessionInfo.serializer(), r) }.getOrNull()?.let { info ->
                _sessions.value = _sessions.value.map { if (it.id == info.id) info else it }
            }
        }
        refreshSessions()
    }

    /** Move one Gemini chat to a Google account; every other chat stays where it is. */
    suspend fun setSessionGeminiAccount(sessionId: String, configDir: String?) {
        gw.request("setSessionGeminiAccount", mapOf("sessionId" to JsonPrimitive(sessionId), "configDir" to (configDir?.let { JsonPrimitive(it) } ?: JsonNull)))
        refreshSessions()
    }

    /** Set the default Gemini account for every chat. */
    suspend fun setGeminiAccount(configDir: String?) {
        val result = gw.request("setGeminiAccount", mapOf("configDir" to (configDir?.let { JsonPrimitive(it) } ?: JsonNull)))
        result?.let { _geminiAccounts.value = json.decodeFromJsonElement(ListSerializer(GeminiAccountInfo.serializer()), it) }
        refreshGemini()
        refreshSessions()
    }

    suspend fun startGeminiLogin(name: String? = null): LoginStarted {
        val params = buildMap<String, JsonElement> {
            if (!name.isNullOrBlank()) put("name", JsonPrimitive(name))
        }
        return json.decodeFromJsonElement(LoginStarted.serializer(), gw.request("startGeminiLogin", params)!!)
    }

    /** The code Google showed (or the address it landed on). Throws when it is refused. */
    suspend fun finishGeminiLogin(loginId: String, code: String): GeminiStatus {
        val status = json.decodeFromJsonElement(
            GeminiStatus.serializer(),
            gw.request("finishGeminiLogin", mapOf("loginId" to JsonPrimitive(loginId), "code" to JsonPrimitive(code)), timeoutMs = 60_000)!!,
        )
        _gemini.value = status
        refreshGemini()
        return status
    }

    // ---------------------------------------------------------------- Codex (OpenAI, a ChatGPT subscription)

    private val _codex = MutableStateFlow<CodexStatus?>(null)
    /** Codex on the server; null until known, and on a server without Codex. */
    val codex: StateFlow<CodexStatus?> = _codex
    private val _codexAccounts = MutableStateFlow<List<CodexAccountInfo>>(emptyList())
    /** Known ChatGPT logins for Codex; a `codexAccounts` push keeps them current. */
    val codexAccounts: StateFlow<List<CodexAccountInfo>> = _codexAccounts
    /** Kept on disk, so a Codex chat's model is named from the first frame. */
    private val _codexModels = MutableStateFlow(readCached(CODEX_MODELS_FILE, ListSerializer(EngineModel.serializer())) ?: emptyList())
    val codexModels: StateFlow<List<EngineModel>> = _codexModels

    /**
     * Codex's status, accounts, and models when signed in. A server without
     * Codex refuses the ops ("Unknown op"): Codex is then not there, and every
     * Codex control stays hidden.
     */
    suspend fun refreshCodex() {
        try {
            _codex.value = json.decodeFromJsonElement(CodexStatus.serializer(), gw.request("codexStatus", waitForConnectionMs = 5_000)!!)
        } catch (e: GatewayException) {
            _codex.value = null
            _codexAccounts.value = emptyList()
            return
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return
        }
        refreshCodexAccounts()
        if (_codex.value?.signedIn == true || _codexAccounts.value.any { it.signedIn }) runCatching {
            val models = json.decodeFromJsonElement(ListSerializer(EngineModel.serializer()), gw.request("listCodexModels", waitForConnectionMs = 5_000)!!)
            _codexModels.value = models
            save(CODEX_MODELS_FILE, ListSerializer(EngineModel.serializer()), models)
        }
    }

    /** The Codex accounts alone: what a sign-in in progress looks at, should its push go astray. */
    suspend fun refreshCodexAccounts() {
        runCatching {
            _codexAccounts.value = json.decodeFromJsonElement(ListSerializer(CodexAccountInfo.serializer()), gw.request("listCodexAccounts", waitForConnectionMs = 5_000)!!)
        }
    }

    /** Install Codex on the server; answers its status after. Takes a while: npm runs there. */
    suspend fun installCodex(): CodexStatus {
        val status = json.decodeFromJsonElement(CodexStatus.serializer(), gw.request("installCodex", timeoutMs = 300_000)!!)
        _codex.value = status
        refreshCodex()
        return status
    }

    /**
     * A device-code sign-in for [name] ("default" or null is ~/.codex): the
     * page to open and the code to enter there. It is done when a
     * `codexAccounts` push shows the account signed in.
     */
    suspend fun startCodexLogin(name: String? = null): CodexLogin {
        val params = buildMap<String, JsonElement> {
            if (!name.isNullOrBlank() && name != "default") put("name", JsonPrimitive(name))
        }
        return json.decodeFromJsonElement(CodexLogin.serializer(), gw.request("startCodexLogin", params, timeoutMs = 60_000)!!)
    }

    /**
     * Give up a sign-in under way. Sent from the store's own scope: the dialog
     * that asks is closing, and its scope goes with it.
     */
    fun cancelCodexLogin(loginId: String) {
        scope.launch { runCatching { gw.request("cancelCodexLogin", mapOf("loginId" to JsonPrimitive(loginId))) } }
    }

    /** Make [configDir] the Codex account every chat runs on (null is ~/.codex). */
    suspend fun setCodexAccount(configDir: String?) {
        val result = gw.request("setCodexAccount", mapOf("configDir" to (configDir?.let { JsonPrimitive(it) } ?: JsonNull)))
        result?.let { r -> runCatching { json.decodeFromJsonElement(ListSerializer(CodexAccountInfo.serializer()), r) }.getOrNull()?.let { _codexAccounts.value = it } }
        refreshCodex()
        refreshSessions()
    }

    /** Move one Codex chat to a ChatGPT account; every other chat stays where it is. */
    suspend fun setSessionCodexAccount(sessionId: String, configDir: String?) {
        gw.request("setSessionCodexAccount", mapOf("sessionId" to JsonPrimitive(sessionId), "configDir" to (configDir?.let { JsonPrimitive(it) } ?: JsonNull)))
        refreshSessions()
    }

    /** Keep [percent] of a Codex account's limits in reserve; null is the default account. */
    suspend fun setCodexAccountReserve(configDir: String?, percent: Int) {
        val result = gw.request(
            "setCodexAccountReserve",
            mapOf("configDir" to (configDir?.let { JsonPrimitive(it) } ?: JsonNull), "percent" to JsonPrimitive(percent)),
        )
        result?.let { _codexAccounts.value = json.decodeFromJsonElement(ListSerializer(CodexAccountInfo.serializer()), it) }
    }

    /** null leaves a setting alone; "" resets it to the default. */
    suspend fun setSessionOptions(sessionId: String, model: String? = null, effort: String? = null) {
        val params = buildMap<String, JsonElement> {
            put("sessionId", JsonPrimitive(sessionId))
            model?.let { put("model", if (it.isEmpty()) JsonNull else JsonPrimitive(it)) }
            effort?.let { put("effort", if (it.isEmpty()) JsonNull else JsonPrimitive(it)) }
        }
        gw.request("setSessionOptions", params)
        refreshSessions()
    }

    suspend fun setPermissionMode(sessionId: String, mode: String) {
        gw.request("setPermissionMode", mapOf("sessionId" to JsonPrimitive(sessionId), "mode" to JsonPrimitive(mode)))
        refreshSessions()
    }

    /** Super bypass on (bypass with it) or off (bypass stays). */
    suspend fun setAutoApprove(sessionId: String, on: Boolean) {
        gw.request("setAutoApprove", mapOf("sessionId" to JsonPrimitive(sessionId), "on" to JsonPrimitive(on)))
        refreshSessions()
    }

    /**
     * The shield's three states, in the order a tap moves through them:
     * ask -> bypass -> super bypass -> ask.
     */
    suspend fun nextPermissionLevel(session: SessionInfo): PermissionLevel {
        val next = PermissionLevel.of(session).next()
        when (next) {
            PermissionLevel.Ask -> setPermissionMode(session.id, "default")
            PermissionLevel.Bypass -> setPermissionMode(session.id, "bypassPermissions")
            PermissionLevel.SuperBypass -> setAutoApprove(session.id, true)
        }
        return next
    }

    /** Move one chat to an account; every other chat stays where it is. */
    suspend fun setSessionAccount(sessionId: String, configDir: String?) {
        gw.request("setSessionAccount", mapOf("sessionId" to JsonPrimitive(sessionId), "configDir" to (configDir?.let { JsonPrimitive(it) } ?: JsonNull)))
        refreshSessions()
    }

    /** Keep [percent] of an account's limits in reserve; null is the default account. */
    suspend fun setAccountReserve(configDir: String?, percent: Int) {
        val result = gw.request(
            "setAccountReserve",
            mapOf("configDir" to (configDir?.let { JsonPrimitive(it) } ?: JsonNull), "percent" to JsonPrimitive(percent)),
        )
        result?.let { _accounts.value = json.decodeFromJsonElement(ListSerializer(AccountInfo.serializer()), it) }
    }

    suspend fun setAccount(configDir: String?) {
        val result = gw.request("setAccount", mapOf("configDir" to (configDir?.let { JsonPrimitive(it) } ?: JsonNull)))
        result?.let { _accounts.value = json.decodeFromJsonElement(ListSerializer(AccountInfo.serializer()), it) }
    }

    /** purpose "token": `claude setup-token` for that account, a long-lived token for a bot; the account in use stays. */
    suspend fun startLogin(name: String, purpose: String = "login"): LoginStarted =
        json.decodeFromJsonElement(
            LoginStarted.serializer(),
            gw.request("startLogin", mapOf("name" to JsonPrimitive(name), "purpose" to JsonPrimitive(purpose)))!!,
        )

    suspend fun submitLoginCode(loginId: String, code: String): LoginResult {
        val result = json.decodeFromJsonElement(
            LoginResult.serializer(),
            gw.request("submitLoginCode", mapOf("loginId" to JsonPrimitive(loginId), "code" to JsonPrimitive(code)), timeoutMs = 60_000)!!,
        )
        refreshOptions()
        return result
    }

    // ---------------------------------------------------------------- MCP servers (/mcp)

    private fun mcpParams(sessionId: String, server: String? = null, vararg more: Pair<String, JsonElement>): Map<String, JsonElement> =
        buildMap {
            put("sessionId", JsonPrimitive(sessionId))
            server?.let { put("server", JsonPrimitive(it)) }
            putAll(more)
        }

    /** The daemon may start Claude Code for the list, and a sign-in exchanges then reconnects (30s each): longer than an ordinary request. */
    private suspend fun mcpPanel(op: String, params: Map<String, JsonElement>): McpPanel =
        Mcp.panel(gw.request(op, params, timeoutMs = MCP_TIMEOUT_MS, waitForConnectionMs = 10_000)!!)

    private val MCP_TIMEOUT_MS = 75_000L

    suspend fun mcpServers(sessionId: String): McpPanel = mcpPanel("mcpServers", mcpParams(sessionId))
    suspend fun mcpReconnect(sessionId: String, server: String): McpPanel = mcpPanel("mcpReconnect", mcpParams(sessionId, server))
    suspend fun mcpSetEnabled(sessionId: String, server: String, enabled: Boolean): McpPanel =
        mcpPanel("mcpSetEnabled", mcpParams(sessionId, server, "enabled" to JsonPrimitive(enabled)))
    suspend fun mcpSignIn(sessionId: String, server: String): McpSignIn =
        Mcp.signIn(gw.request("mcpSignIn", mcpParams(sessionId, server), timeoutMs = MCP_TIMEOUT_MS, waitForConnectionMs = 10_000)!!)
    suspend fun mcpSignInCallback(sessionId: String, server: String, callbackUrl: String): McpPanel =
        mcpPanel("mcpSignInCallback", mcpParams(sessionId, server, "callbackUrl" to JsonPrimitive(callbackUrl)))
    suspend fun mcpSignOut(sessionId: String, server: String): McpPanel = mcpPanel("mcpSignOut", mcpParams(sessionId, server))

    // ---------------------------------------------------------------- feed, files, stats

    /**
     * The feed is wanted by its screen and, when it runs, by the background
     * notifier: counted, so leaving the feed screen doesn't turn it off under
     * the notifier.
     */
    fun wantFeed(wanted: Boolean) {
        val users = if (wanted) feedUsers.incrementAndGet() else feedUsers.decrementAndGet().coerceAtLeast(0)
        if (users == 0) feedUsers.set(0)
        val was = feedWanted
        feedWanted = users > 0
        if (feedWanted && !was) scope.launch { runCatching { subscribeFeed() } }
    }

    private val feedUsers = java.util.concurrent.atomic.AtomicInteger(0)

    private val _incoming = kotlinx.coroutines.flow.MutableSharedFlow<Pair<String, JsonObject>>(extraBufferCapacity = 128)
    /** Every event from every chat this app hears, as it arrives: what notifications are made from. */
    val incoming: kotlinx.coroutines.flow.SharedFlow<Pair<String, JsonObject>> = _incoming

    /** Chats on screen right now, so a notification isn't raised for what you are looking at. */
    fun isOpen(sessionId: String): Boolean = sessionId in open

    suspend fun workPlaces(sessionId: String): List<WorkPlace> =
        json.decodeFromJsonElement(WorkPlaces.serializer(), gw.request("workPlaces", mapOf("sessionId" to JsonPrimitive(sessionId)))!!).places

    suspend fun claudeSessions(): List<ClaudeSessionCandidate> =
        json.decodeFromJsonElement(ListSerializer(ClaudeSessionCandidate.serializer()), gw.request("listClaudeSessions", timeoutMs = 30_000)!!)

    suspend fun importClaudeSession(file: String): SessionInfo {
        val info = json.decodeFromJsonElement(SessionInfo.serializer(), gw.request("importClaudeSession", mapOf("file" to JsonPrimitive(file)), timeoutMs = 60_000)!!)
        refreshSessions()
        return info
    }

    private suspend fun subscribeFeed() {
        val result = gw.request("feed", mapOf("limit" to JsonPrimitive(FEED_KEEP))) ?: return
        _feed.value = json.decodeFromJsonElement(ListSerializer(FeedItem.serializer()), result)
        save(FEED_FILE, ListSerializer(FeedItem.serializer()), _feed.value)
    }

    suspend fun list(path: String): FsListing =
        json.decodeFromJsonElement(FsListing.serializer(), gw.request("fsList", mapOf("path" to JsonPrimitive(path)))!!)

    /**
     * A source file coloured by the server as VS Code colours it, in [theme]
     * ("light-plus" or "dark-vs"). An older server ignores the theme and
     * answers in Light+; its own fg and bg come with it, so it still reads.
     */
    suspend fun highlight(path: String, theme: String = "light-plus"): Highlighted {
        val o = gw.request("fsHighlight", mapOf("path" to JsonPrimitive(path), "theme" to JsonPrimitive(theme)), timeoutMs = 60_000)!!.jsonObject
        val lines = (o["lines"] as JsonArray).map { line ->
            (line as JsonArray).map { span ->
                val a = span as JsonArray
                Span(a[0].jsonPrimitive.content, (a[1] as? JsonPrimitive)?.contentOrNull, (a[2] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0)
            }
        }
        return Highlighted(
            language = o["language"]?.jsonPrimitive?.contentOrNull ?: "text",
            fg = o["fg"]?.jsonPrimitive?.contentOrNull ?: "#000000",
            bg = o["bg"]?.jsonPrimitive?.contentOrNull ?: "#ffffff",
            lines = lines,
            truncated = o["truncated"]?.jsonPrimitive?.content == "true",
        )
    }

    /** Make a new folder on the server. */
    suspend fun mkdir(path: String) {
        gw.request("fsMkdir", mapOf("path" to JsonPrimitive(path)))
    }

    suspend fun read(path: String, offset: Long = 0): FsRead = json.decodeFromJsonElement(
        FsRead.serializer(),
        gw.request("fsRead", mapOf("path" to JsonPrimitive(path), "offset" to JsonPrimitive(offset)))!!,
    )

    /** The newest app release; with [download], fetched to the server first so the phone can take it. */
    suspend fun appRelease(download: Boolean): AppRelease = json.decodeFromJsonElement(
        AppRelease.serializer(),
        gw.request("appRelease", mapOf("download" to JsonPrimitive(download)), timeoutMs = 180_000, waitForConnectionMs = 10_000)!!,
    )

    /** Move a chat to another folder on the server; its next turn runs there. */
    suspend fun setSessionCwd(sessionId: String, cwd: String) {
        gw.request("setSessionCwd", mapOf("sessionId" to JsonPrimitive(sessionId), "cwd" to JsonPrimitive(cwd)))
        refreshSessions()
    }

    suspend fun stats(): ServerStats =
        json.decodeFromJsonElement(ServerStats.serializer(), gw.request("serverStats", waitForConnectionMs = 5_000)!!)

    // ---------------------------------------------------------------- rescue
    //
    // These are for a machine on its knees, so they wait briefly and fail
    // loudly: a stale list the screen labels with its age beats a spinner.
    // A kill is never retried here -- the pid could be reused -- the user
    // looks at the fresh list and decides again.

    suspend fun processes(limit: Int = 40): ProcessSnapshot = json.decodeFromJsonElement(
        ProcessSnapshot.serializer(),
        gw.request("processes", mapOf("limit" to JsonPrimitive(limit)), timeoutMs = 10_000, waitForConnectionMs = 5_000)!!,
    )

    suspend fun killProcess(pid: Int, force: Boolean, tree: Boolean): KillResult = json.decodeFromJsonElement(
        KillResult.serializer(),
        gw.request(
            "killProcess",
            mapOf(
                "pid" to JsonPrimitive(pid),
                "signal" to JsonPrimitive(if (force) "SIGKILL" else "SIGTERM"),
                "tree" to JsonPrimitive(tree),
            ),
            timeoutMs = 15_000,
            waitForConnectionMs = 10_000,
        )!!,
    )

    suspend fun reapOrphans(force: Boolean = false): ReapResult = json.decodeFromJsonElement(
        ReapResult.serializer(),
        gw.request(
            "reapOrphans",
            mapOf("signal" to JsonPrimitive(if (force) "SIGKILL" else "SIGTERM")),
            timeoutMs = 15_000,
            waitForConnectionMs = 10_000,
        )!!,
    )

    // ---------------------------------------------------------------- internals

    private fun logFor(sessionId: String): SessionLog = logs.getOrPut(sessionId) {
        SessionLog(readCached(cacheName(sessionId), ListSerializer(JsonObject.serializer())) ?: emptyList())
    }

    private fun flowFor(sessionId: String): MutableStateFlow<List<JsonObject>> =
        logFlows.getOrPut(sessionId) { MutableStateFlow(logFor(sessionId).events) }

    private fun deltaFor(sessionId: String): MutableStateFlow<String> =
        deltaFlows.getOrPut(sessionId) { MutableStateFlow("") }

    private val thinkingFlows = java.util.concurrent.ConcurrentHashMap<String, MutableStateFlow<String>>()

    private fun thinkingFor(sessionId: String): MutableStateFlow<String> =
        thinkingFlows.getOrPut(sessionId) { MutableStateFlow("") }

    private fun publish(sessionId: String) {
        val log = logFor(sessionId)
        // Everything scrolled back through stays on screen; only the copy on
        // disk is bounded. Reopened later, the cache starts above seq 0, and
        // that alone says there is more to load.
        flowFor(sessionId).value = log.events
        save(cacheName(sessionId), ListSerializer(JsonObject.serializer()), log.newest(CACHE_KEEP))
    }

    private fun cacheName(sessionId: String) = "cache/$sessionId.json"

    private fun <T> readCached(name: String, serializer: kotlinx.serialization.KSerializer<T>): T? =
        runCatching { json.decodeFromString(serializer, File(dir, name).readText()) }.getOrNull()

    /** Debounced, atomic: a burst of events is one write, and a crash mid-write loses nothing. */
    private fun <T> save(name: String, serializer: kotlinx.serialization.KSerializer<T>, value: T) =
        saveText(name) { json.encodeToString(serializer, value) }

    private fun saveText(name: String, text: () -> String) {
        saveJobs[name]?.cancel()
        saveJobs[name] = scope.launch {
            delay(SAVE_DEBOUNCE_MS)
            runCatching {
                val file = File(dir, name)
                file.parentFile?.mkdirs()
                val tmp = File(file.path + ".tmp")
                tmp.writeText(text())
                if (!tmp.renameTo(file)) {
                    file.delete()
                    tmp.renameTo(file)
                }
            }
        }
    }

    companion object {
        private const val SESSIONS_FILE = "sessions.json"
        private const val FEED_FILE = "feed.json"
        private const val GEMINI_MODELS_FILE = "gemini-models.json"
        private const val CODEX_MODELS_FILE = "codex-models.json"
        private const val REPLAY_LIMIT = 300
        private const val CACHE_KEEP = 500
        private const val FEED_KEEP = 600
        private const val HISTORY_PAGE = 200
        /** How much of what followed is shown with a moment in the chat. */
        private const val MOMENT_AFTER = 40
        private val RETRY_STEPS_MS = longArrayOf(3_000, 10_000, 30_000, 60_000)
        /** Raw bytes per upload chunk: a few seconds each on a poor link, so a drop costs little. */
        private const val UPLOAD_CHUNK = 256 * 1024
        /** Raw bytes per HTTP upload request. */
        private const val HTTP_CHUNK = 4 * 1024 * 1024
        private const val SAVE_DEBOUNCE_MS = 400L
        /** After these, Claude is no longer thinking: the live thinking line goes. */

        val FEED_TYPES = setOf(
            "user_message", "assistant_text", "tool_use", "tool_result",
            "permission_request", "question_request", "permission_resolved", "result",
        )

        fun typeOf(stored: JsonObject): String? =
            (stored["event"] as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull

        fun clientIdOf(stored: JsonObject): String? =
            (stored["event"] as? JsonObject)?.get("clientMessageId")?.jsonPrimitive?.contentOrNull
    }
}
