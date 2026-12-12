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
        cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }

    fun current(): Network? = all().firstOrNull()

    /** HTTP client whose sockets and DNS lookups go through [network] only. */
    fun httpFor(network: Network): OkHttpClient {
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
                Log.d(TAG, "net=${network.networkHandle} ${r.method} ${r.url.scheme}://${r.url.host}")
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
