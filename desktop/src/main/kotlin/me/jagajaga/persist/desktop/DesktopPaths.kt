package me.jagajaga.persist.desktop

import java.io.File

/**
 * Where the desktop app keeps things, as each system expects: on a Mac
 * ~/Library/Application Support/Claude Persist for settings, login and the
 * chats it last saw, and ~/Library/Caches/Claude Persist for files fetched
 * to view. Elsewhere (a Linux box running it for a check) the XDG folders.
 */
class DesktopPaths(
    private val home: File = File(System.getProperty("user.home")),
    private val os: String = System.getProperty("os.name").orEmpty(),
    private val env: Map<String, String> = System.getenv(),
) {
    val isMac: Boolean get() = os.lowercase().startsWith("mac")

    /** Settings, the login, and the store's own files. */
    val support: File
        get() = env["CLAUDE_PERSIST_HOME"]?.let(::File)
            ?: if (isMac) File(home, "Library/Application Support/$APP")
            else File(env["XDG_CONFIG_HOME"]?.let(::File) ?: File(home, ".config"), DIR)

    /** Throwaway copies, which the system may clear. */
    val cache: File
        get() = env["CLAUDE_PERSIST_HOME"]?.let { File(it, "cache") }
            ?: if (isMac) File(home, "Library/Caches/$APP")
            else File(env["XDG_CACHE_HOME"]?.let(::File) ?: File(home, ".cache"), DIR)

    /** Where a download goes: the user's Downloads. */
    val downloads: File get() = File(home, "Downloads")

    val settings: File get() = File(support, "settings.properties")
    val cookies: File get() = File(support, "cookies.json")
    val data: File get() = File(support, "persist")

    companion object {
        const val APP = "Claude Persist"
        const val DIR = "claude-persist"
    }
}
