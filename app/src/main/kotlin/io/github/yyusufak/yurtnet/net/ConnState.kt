package io.github.yyusufak.yurtnet.net

import io.github.yyusufak.yurtnet.core.Probe

/**
 * What the app currently knows about this phone's connection, kept app-wide in memory (AppContainer.connState)
 * and updated by everything that learns the truth: probes (service, worker, home), the home screen's portal
 * reads and the logins. UNKNOWN is the state after a process start, before anything was learned.
 */
enum class ConnState { UNKNOWN, CONNECTED, LOGIN_REQUIRED, NOT_ON_GSB }

/** [state] as learned at [atMs] (wall clock). A CONNECTED older than [CONNECTED_FRESH_MS] no longer counts. */
data class ConnSnapshot(val state: ConnState = ConnState.UNKNOWN, val atMs: Long = 0L)

/**
 * How long a "connected" stays believable without a new confirmation. With auto-reconnect off nothing probes, so
 * after this the widget goes back to offering Bağlan instead of showing a "Bağlı" that may have dropped.
 */
const val CONNECTED_FRESH_MS = 10 * 60_000L

/**
 * What a probe tells about the connection, or null when it tells nothing: OnlineUnverified (generate_204 failed
 * but the portal page looked fine) proves neither a session nor its absence.
 */
fun Probe.toConnState(): ConnState? = when (this) {
    Probe.Online -> ConnState.CONNECTED
    Probe.CaptivePortal -> ConnState.LOGIN_REQUIRED
    Probe.NoWifi -> ConnState.NOT_ON_GSB
    Probe.OnlineUnverified -> null
}
