package me.jagajaga.persist.ui.chat

import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** What was typed into each chat and not sent, so swiping away and back keeps it. */
object Drafts {
    private val shape = MapSerializer(String.serializer(), String.serializer())
    private val drafts = LinkedHashMap<String, String>()
    private var file: File? = null

    /** Keep them in [file] too, so quitting, or restarting into an update, loses nothing typed. */
    @Synchronized
    fun keepIn(file: File) {
        this.file = file
        drafts.clear()
        runCatching { drafts += Json.decodeFromString(shape, file.readText()) }
    }

    @Synchronized
    fun get(sessionId: String): String = drafts[sessionId] ?: ""

    @Synchronized
    fun put(sessionId: String, text: String) {
        if (text == get(sessionId)) return
        if (text.isEmpty()) drafts.remove(sessionId) else drafts[sessionId] = text
        val file = file ?: return
        runCatching {
            file.parentFile.mkdirs()
            val next = File(file.path + ".new")
            next.writeText(Json.encodeToString(shape, drafts))
            Files.move(next.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }
    }
}
