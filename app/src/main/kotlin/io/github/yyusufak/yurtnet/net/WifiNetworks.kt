package io.github.yyusufak.yurtnet.net

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import io.github.yyusufak.yurtnet.BuildConfig
import io.github.yyusufak.yurtnet.core.PortalClient
import java.io.IOException
import java.net.InetAddress
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Finds the Wi-Fi [Network] and builds HTTP clients bound to it, so portal traffic never falls back to mobile data.
 * The Wi-Fi network is looked up by transport, not by "default network": a captive Wi-Fi that fails validation
 * is not the default network while mobile data is up, but it is still listed here.
 * Needs no location permission and never reads the SSID.
 */
class WifiNetworks(private val cm: ConnectivityManager) {

    /** Every connected Wi-Fi network (normally zero or one). */
    @Suppress("DEPRECATION") // allNetworks is the only way to list non-default networks without CHANGE_NETWORK_STATE.
    fun all(): List<Network> = cm.allNetworks.filter { network ->
        cm.getNetworkCapabilities(network)?.let { isWifiUplink(it::hasTransport, it::hasCapability) } == true
    }

    fun current(): Network? = all().firstOrNull()

    private val clients = PerKeyCache<Long, OkHttpClient> { handle -> build(handle) }
    private val byHandle = HashMap<Long, Network>()

    /**
     * HTTP client whose sockets and DNS lookups go through [network] only. One instance (own connection pool and
     * dispatcher) is kept per network; derive variants with newBuilder() so they share it.
     */
    fun httpFor(network: Network): OkHttpClient = synchronized(byHandle) {
        byHandle[network.networkHandle] = network
        val alive = all().map { it.networkHandle }
        byHandle.keys.retainAll((alive + network.networkHandle).toSet())
        clients.get(network.networkHandle, alive)
    }

    private fun build(handle: Long): OkHttpClient {
        val network = checkNotNull(byHandle[handle])
        val builder = PortalClient.defaultHttp().newBuilder()
            .socketFactory(network.socketFactory)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> = network.getAllByName(hostname).toList()
            })
        if (BuildConfig.DEBUG) {
            // Debug only: lets `adb logcat -s YurtNet` show that every hop leaves over Wi-Fi.
            // Logs method, host and network handle only: never path, query, body, headers or cookies.
            builder.addNetworkInterceptor { chain ->
                val r = chain.request()
                Log.d(TAG, "net=$handle ${r.method} ${r.url.scheme}://${r.url.host}")
                chain.proceed(r)
            }
        }
        return builder.build()
    }

    private companion object {
        const val TAG = "YurtNet"
    }
}

/** Cancellation-aware await of a call. The caller owns (and must close) the response. */
internal suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            cont.resume(response) { response.close() }
        }
    })
}

/**
 * Whether a network with these transports and capabilities is a Wi-Fi the phone is connected to.
 * VPNs running over Wi-Fi also report TRANSPORT_WIFI, hence NOT_VPN. So does the phone's own hotspot, which has no
 * DNS and no way out, hence INTERNET (a captive Wi-Fi has it too). VALIDATED is deliberately not required: a Wi-Fi
 * still waiting for its portal login is exactly the case we care about.
 */
internal fun isWifiUplink(hasTransport: (Int) -> Boolean, hasCapability: (Int) -> Boolean): Boolean =
    hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
        hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
        hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
