package io.github.yyusufak.yurtnet.net

import android.net.Network
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Request

/**
 * Decides whether a Wi-Fi network is the dorm network without reading its SSID (no location permission):
 * the portal host answers there and nowhere else.
 */
class GsbDetector(private val wifi: WifiNetworks) {

    private val mutex = Mutex()

    @Volatile
    private var cached: Network? = null

    /** The last network that was detected as GSB, kept after [invalidate]; see [lastKnownConnected]. */
    @Volatile
    private var lastDetected: Network? = null

    /**
     * The Wi-Fi network on which https://wifi.gsb.gov.tr/ answers (any HTTP response), else null. The TCP connect
     * must succeed within 3 s; the answer itself may take up to 15 s, because at busy hours the portal needs
     * 3 to 11 s for the TLS handshake and the page while the phone is very much on GSBWIFI.
     * The detected network is remembered until it disappears or [invalidate] is called, so the probe and the
     * portal client always use the same network.
     */
    suspend fun gsbNetwork(): Network? = mutex.withLock {
        val present = wifi.all()
        cached?.takeIf { it in present }?.let { return@withLock it }
        cached = null
        for (network in present) {
            if (answers(network)) {
                cached = network
                lastDetected = network
                return@withLock network
            }
        }
        null
    }

    /**
     * The last network detected as GSB, if that very Network object is still a connected Wi-Fi. A single slow portal
     * answer does not make the phone leave the network, so the service may keep treating it as GSB. Never used to
     * send credentials: logins still need a fresh [gsbNetwork].
     */
    fun lastKnownConnected(): Network? = lastDetected?.takeIf { it in wifi.all() }

    /** Forget [network] (a request on it failed) so the next [gsbNetwork] call detects again. */
    fun invalidate(network: Network) {
        if (cached == network) cached = null
    }

    private suspend fun answers(network: Network): Boolean {
        val client = wifi.httpFor(network).newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
        return try {
            client.newCall(Request.Builder().url(PORTAL).get().build()).await().close()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    private companion object {
        const val PORTAL = "https://wifi.gsb.gov.tr/"
    }
}
