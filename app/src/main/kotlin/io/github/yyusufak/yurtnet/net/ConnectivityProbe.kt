package io.github.yyusufak.yurtnet.net

import android.net.Network
import io.github.yyusufak.yurtnet.core.CookieStore
import io.github.yyusufak.yurtnet.core.PortalClient
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.core.Probe
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import okhttp3.Request

/**
 * Pure decision of the probe, kept apart from the network code so it can be unit tested.
 * [code] is the HTTP status of generate_204 (null when the request failed). Only 204 proves internet access;
 * anything else asks [portalState]: LoginRequired (or DeviceLimit: the account is open on another device) means this device is not online, while LoggedIn and
 * Unknown (page not understood) and Unreachable count as OnlineUnverified (no login, but no proven internet either:
 * the quality history records them as failures).
 */
internal suspend fun decideProbe(code: Int?, portalState: suspend () -> PortalState): Probe {
    if (code == 204) return Probe.Online
    return when (portalState()) {
        PortalState.LoginRequired -> Probe.CaptivePortal
        // The account is open on another device: this one is not online (and not a password problem). Treated as
        // captive so the login path runs, where ReconnectLogin turns it into a DeviceLimit failure (back-off).
        is PortalState.DeviceLimit -> Probe.CaptivePortal
        is PortalState.LoggedIn -> Probe.OnlineUnverified
        is PortalState.Unknown -> Probe.OnlineUnverified
        is PortalState.Unreachable -> Probe.OnlineUnverified
    }
}

/** Periodic connectivity check, always over the Wi-Fi network (never mobile data). */
class ConnectivityProbe(
    private val wifi: WifiNetworks,
    private val gsb: GsbDetector,
    private val cookies: CookieStore,
    /** Told every result (the app-wide connection state, see [ConnState]). */
    private val onResult: (Probe) -> Unit = {},
) {

    suspend fun probe(): Probe = probeOnce().also(onResult)

    private suspend fun probeOnce(): Probe {
        // NoWifi only when there is no Wi-Fi at all. Prefer the detected GSB network (same one the portal uses).
        val network = gsb.gsbNetwork() ?: wifi.current() ?: return Probe.NoWifi
        val http = wifi.httpFor(network)
        val code = generate204(http, network)
        // Bounded: generate_204 (5 s) + portal state (6 s) is about 11 s worst case.
        val portalHttp = http.newBuilder().callTimeout(6, TimeUnit.SECONDS).build()
        return decideProbe(code) { PortalClient(portalHttp, cookies).state() }
    }

    /** HTTP status of generate_204 with redirects not followed (a captive portal answers 302), null on failure. */
    private suspend fun generate204(http: okhttp3.OkHttpClient, network: Network): Int? {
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
            if (e is IOException) gsb.invalidate(network)
            null
        }
    }

    private companion object {
        const val CHECK_URL = "http://connectivitycheck.gstatic.com/generate_204"
    }
}
