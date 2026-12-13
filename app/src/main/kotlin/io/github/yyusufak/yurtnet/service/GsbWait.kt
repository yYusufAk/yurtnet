package io.github.yyusufak.yurtnet.service

import kotlinx.coroutines.delay

/** Consecutive missed detections after which the service gives up on a non-GSB Wi-Fi (about 10 min at 30 s). */
const val GSB_MISS_LIMIT = 20

/**
 * The service's start-up detection. A missed detection (the portal answered slowly or oddly for one request) is
 * transient while a Wi-Fi network is connected, so the service stays alive and re-detects every [intervalMs]; no
 * credentials are sent while undetected (every login re-checks the GSB network itself). Ends with null only when
 * there is no Wi-Fi at all, [isPaused] turns true, or [missLimit] consecutive misses on a Wi-Fi are used up (a home
 * Wi-Fi: the Wi-Fi watch starts the service again when the network changes). [detect] may return the last known GSB
 * network while that very Network is still connected.
 */
suspend fun <T : Any> awaitGsbNetwork(
    detect: suspend () -> T?,
    wifiConnected: () -> Boolean,
    isPaused: () -> Boolean = { false },
    intervalMs: Long = 30_000L,
    missLimit: Int = GSB_MISS_LIMIT,
): T? {
    var misses = 0
    while (true) {
        detect()?.let { return it }
        if (!wifiConnected() || isPaused()) return null
        if (++misses >= missLimit) return null
        delay(intervalMs)
        if (isPaused()) return null
    }
}
