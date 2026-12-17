package me.jagajaga.persist

/**
 * Where the app keeps its choices: SharedPreferences on a phone, a file in
 * Application Support on a Mac. The same few calls as SharedPreferences.
 */
interface Prefs {
    fun getString(key: String, default: String?): String?
    fun getInt(key: String, default: Int): Int
    fun getBoolean(key: String, default: Boolean): Boolean
    fun putString(key: String, value: String?)
    fun putInt(key: String, value: Int)
    fun putBoolean(key: String, value: Boolean)
}

/** Where the server is, as the user entered it, and the app's other choices. */
class Settings(private val prefs: Prefs) {

    /**
     * The code-server address the user entered, or null until they have:
     * there is no built-in server, and the app asks for one first.
     */
    var server: String?
        get() = me.jagajaga.persist.net.ServerAddress.stored(prefs.getString("baseUrl", null))
        set(value) = prefs.putString("baseUrl", value?.trim()?.trimEnd('/'))

    val hasServer: Boolean get() = server != null

    /** The server's address; empty only before one is set, when nothing connects. */
    val baseUrl: String get() = server.orEmpty()

    /** A link on this server, which may carry its login. */
    fun isOurs(url: String): Boolean = me.jagajaga.persist.net.ServerAddress.isUnder(url, server)

    var gatewayPort: Int
        get() = prefs.getInt("gatewayPort", DEFAULT_PORT)
        set(value) = prefs.putInt("gatewayPort", value)

    /** code-server proxies /proxy/<port>/ to localhost:<port>, behind its login. */
    val wsUrl: String
        get() = baseUrl.replaceFirst(Regex("^http"), "ws") + "/proxy/$gatewayPort/ws"

    /** A desktop window's sidebar: how wide it was left, and whether it was there. */
    var sidebarWidth: Int
        get() = prefs.getInt("sidebarWidth", 270)
        set(value) = prefs.putInt("sidebarWidth", value)
    var sidebarShown: Boolean
        get() = prefs.getBoolean("sidebarShown", true)
        set(value) = prefs.putBoolean("sidebarShown", value)

    /** How the sidebar lists the chats (a ChatGrouping's name). */
    var chatGrouping: String?
        get() = prefs.getString("chatGrouping", null)
        set(value) = prefs.putString("chatGrouping", value)

    /** Notify when a chat needs you: a permission to allow, a question to answer. */
    var notifyNeedsMe: Boolean
        get() = prefs.getBoolean("notifyNeedsMe", prefs.getBoolean("notify", false))
        set(value) = prefs.putBoolean("notifyNeedsMe", value)

    /** Notify when a turn finishes. */
    var notifyDone: Boolean
        get() = prefs.getBoolean("notifyDone", prefs.getBoolean("notify", false))
        set(value) = prefs.putBoolean("notifyDone", value)

    /** The background connection runs while either kind of notification is on (see NotifyService). */
    val notify: Boolean get() = notifyNeedsMe || notifyDone

    /** The look the app wears: a [me.jagajaga.persist.ui.ThemeChoice] id; Light until chosen. */
    var theme: String
        get() = prefs.getString("theme", null) ?: me.jagajaga.persist.ui.ThemeChoice.Light.id
        set(value) = prefs.putString("theme", value)

    /** This phone's Firebase token, once Google has given one. */
    var pushToken: String?
        get() = prefs.getString("pushToken", null)
        set(value) = prefs.putString("pushToken", value)

    /** The server took the token and can send through Google: no background connection needed. */
    var pushActive: Boolean
        get() = prefs.getBoolean("pushActive", false)
        set(value) = prefs.putBoolean("pushActive", value)

    /** The gateway over plain HTTP, through the same proxy and login. */
    val httpBase: String get() = "$baseUrl/proxy/$gatewayPort"

    /** A server file, for viewing, playing or downloading. */
    fun fileUrl(path: String): String = "$httpBase/file?path=" + java.net.URLEncoder.encode(path, "UTF-8")

    companion object {
        const val DEFAULT_PORT = 7790
    }
}
