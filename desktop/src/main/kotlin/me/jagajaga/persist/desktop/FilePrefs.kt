package me.jagajaga.persist.desktop

import me.jagajaga.persist.Prefs
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

/**
 * The settings as a properties file, written whole to a temporary file and
 * moved into place, so a crash mid-write leaves the old settings, never half
 * of them. Readable by the user alone.
 */
class FilePrefs(private val file: File) : Prefs {
    private val props = Properties()

    init {
        if (file.exists()) runCatching { file.inputStream().use { props.load(it) } }
    }

    @Synchronized
    override fun getString(key: String, default: String?): String? = props.getProperty(key) ?: default

    @Synchronized
    override fun getInt(key: String, default: Int): Int = props.getProperty(key)?.toIntOrNull() ?: default

    @Synchronized
    override fun getBoolean(key: String, default: Boolean): Boolean = when (props.getProperty(key)) {
        "true" -> true
        "false" -> false
        else -> default
    }

    override fun putString(key: String, value: String?) = set(key, value)
    override fun putInt(key: String, value: Int) = set(key, value.toString())
    override fun putBoolean(key: String, value: Boolean) = set(key, value.toString())

    @Synchronized
    private fun set(key: String, value: String?) {
        if (value == null) props.remove(key) else props.setProperty(key, value)
        save()
    }

    private fun save() {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, ".${file.name}.tmp")
        tmp.outputStream().use { props.store(it, "Claude Persist settings") }
        Private.restrict(tmp)
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}

/** Files only their owner may read: the login, the settings. */
internal object Private {
    fun restrict(file: File) {
        runCatching {
            Files.setPosixFilePermissions(file.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"))
        }
    }
}
