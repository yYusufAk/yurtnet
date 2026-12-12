package io.github.yyusufak.yurtnet.net

import android.net.Network
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import okhttp3.Request

/**
 * Decides whether a Wi-Fi network is the dorm network without reading its SSID (no location permission):
 * the portal host answers there and nowhere else.
 */
class GsbDetector(private val wifi: WifiNetworks) {

    /** The Wi-Fi network on which https://wifi.gsb.gov.tr/ answers (any HTTP response) within 3 s, else null. */
    suspend fun gsbNetwork(): Network? {
        for (network in wifi.all()) {
            if (answers(network)) return network
        }
        return null
    }

    private suspend fun answers(network: Network): Boolean {
        val client = wifi.httpFor(network).newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .callTimeout(3, TimeUnit.SECONDS)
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
