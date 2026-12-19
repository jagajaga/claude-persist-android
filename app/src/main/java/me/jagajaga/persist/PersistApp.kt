package me.jagajaga.persist

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.webkit.CookieManager
import me.jagajaga.persist.android.AndroidPlatform
import me.jagajaga.persist.net.ConnectionState
import me.jagajaga.persist.net.GatewayClient
import java.io.File

/** The settings in SharedPreferences, as they always were. */
class SharedPrefs(context: Context) : Prefs {
    private val prefs: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    override fun getString(key: String, default: String?): String? = prefs.getString(key, default)
    override fun getInt(key: String, default: Int): Int = prefs.getInt(key, default)
    override fun getBoolean(key: String, default: Boolean): Boolean = prefs.getBoolean(key, default)
    override fun putString(key: String, value: String?) = prefs.edit().putString(key, value).apply()
    override fun putInt(key: String, value: Int) = prefs.edit().putInt(key, value).apply()
    override fun putBoolean(key: String, value: Boolean) = prefs.edit().putBoolean(key, value).apply()
}

class PersistApp : Application() {
    lateinit var container: Container
        private set

    override fun onCreate() {
        super.onCreate()
        val settings = Settings(SharedPrefs(this))
        container = Container(
            settings = settings,
            dataDir = File(filesDir, "persist"),
            platform = AndroidPlatform(this),
            // The Authelia session lives in the WebView's cookie jar after login.
            cookie = { CookieManager.getInstance().getCookie(settings.baseUrl) },
        )
        watchNetwork(this, container.gateway)
        me.jagajaga.persist.notify.UpdateAlerts.watch(this)
    }
}

val Context.container: Container get() = (applicationContext as PersistApp).container

/**
 * Any change of network is a reason to reconnect now rather than wait out
 * the backoff: Wi-Fi to mobile, mobile coming back after a tunnel, a VPN
 * starting. This is most of what "survives a bad network" means in practice.
 */
private fun watchNetwork(context: Context, gateway: GatewayClient) {
    val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
    cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = gateway.reconnectNow()
        // Coming back to the front, the app's network is unblocked a moment
        // after it starts: that moment is when to connect, not a backoff later.
        override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
            if (!blocked) gateway.reconnectNow()
        }
        // Capabilities change all the time (signal, bandwidth estimates): only
        // a link that is down is worth a retry. Resetting the backoff at every
        // change kept a phone with no route to the server retrying nonstop.
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) && gateway.state.value !is ConnectionState.Online) gateway.reconnectNow(eager = false)
        }
    })
}
