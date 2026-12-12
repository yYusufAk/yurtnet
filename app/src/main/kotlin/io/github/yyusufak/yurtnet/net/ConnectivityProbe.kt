package io.github.yyusufak.yurtnet.net

import io.github.yyusufak.yurtnet.core.CookieStore
import io.github.yyusufak.yurtnet.core.PortalClient
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.core.Probe
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import okhttp3.Request

/**
 * Pure decision of the probe, kept apart from the network code so it can be unit tested.
 * [code] is the HTTP status of generate_204 (null when the request failed). Only 204 proves internet access;
 * anything else asks [portalState]: LoginRequired means the captive portal is blocking us, while LoggedIn and
 * Unknown (page not understood / unreachable) count as Online so the service never logs in blindly.
 */
internal suspend fun decideProbe(code: Int?, portalState: suspend () -> PortalState): Probe {
    if (code == 204) return Probe.Online
    return when (portalState()) {
        PortalState.LoginRequired -> Probe.CaptivePortal
        is PortalState.LoggedIn -> Probe.Online
        is PortalState.Unknown -> Probe.Online
    }
}

/** Periodic connectivity check, always over the Wi-Fi network (never mobile data). */
class ConnectivityProbe(private val wifi: WifiNetworks, private val cookies: CookieStore) {

    suspend fun probe(): Probe {
        val network = wifi.current() ?: return Probe.NoWifi
        val http = wifi.httpFor(network)
        return decideProbe(generate204(http)) { PortalClient(http, cookies).state() }
    }

    /** HTTP status of generate_204 with redirects not followed (a captive portal answers 302), null on failure. */
    private suspend fun generate204(http: okhttp3.OkHttpClient): Int? {
        val client = http.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
        return try {
            client.newCall(Request.Builder().url(CHECK_URL).get().build()).await().use { it.code }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private companion object {
        const val CHECK_URL = "http://connectivitycheck.gstatic.com/generate_204"
    }
}
