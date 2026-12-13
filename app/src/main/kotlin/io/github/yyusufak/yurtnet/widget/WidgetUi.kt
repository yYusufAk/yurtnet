package io.github.yyusufak.yurtnet.widget

import io.github.yyusufak.yurtnet.core.DefaultFormatLocale
import io.github.yyusufak.yurtnet.core.PackageType
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.core.QuotaPackage
import io.github.yyusufak.yurtnet.core.quotaFraction
import io.github.yyusufak.yurtnet.core.widgetLine
import io.github.yyusufak.yurtnet.net.CONNECTED_FRESH_MS
import io.github.yyusufak.yurtnet.net.ConnSnapshot
import io.github.yyusufak.yurtnet.net.ConnState
import io.github.yyusufak.yurtnet.core.widgetValue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.transformLatest
import java.util.Locale

/** What the widget reads from disk: the cached quota, when it was fetched, and whether the profile is locked. */
internal data class WidgetCache(val quotas: List<QuotaPackage>, val atMs: Long, val locked: Boolean)

/** What the last tap on Bağlan is doing or did; held in memory by the container and cleared after a while. */
enum class WidgetStatus { IDLE, CONNECTING, NOT_ON_GSB, DEVICE_LIMIT, FAILED }

/** What the chip next to the quota is: an action, a plain status, or the existing "update password" link. */
enum class WidgetChip {
    /** "Bağlan": tap logs in. */
    CONNECT,

    /** "● Bağlı": tapping it re-checks (same action as Bağlan: it sends no login when already logged in). */
    CONNECTED,

    /** "Bağlanıyor…": a run is going. */
    CONNECTING,

    /** The profile's password was refused: opens the app. */
    UPDATE_PASSWORD,
}

/** After a process start the live state is unknown; the cached quota counts as "connected" only while this fresh. */
internal const val FRESH_CACHE_MS = 2 * 60_000L

/**
 * The chip for a connection [conn] learned [connAgeMs] ago, the tap [status], a locked profile and the age of the
 * cached quota ([cacheAgeMs], null when unknown). "Bağlı" needs a recent confirmation ([CONNECTED_FRESH_MS]) or,
 * with nothing learned yet (UNKNOWN), a very fresh cache; everything else offers Bağlan.
 */
internal fun widgetChip(
    conn: ConnState,
    connAgeMs: Long,
    status: WidgetStatus,
    locked: Boolean,
    cacheAgeMs: Long?,
): WidgetChip = when {
    locked -> WidgetChip.UPDATE_PASSWORD
    status == WidgetStatus.CONNECTING -> WidgetChip.CONNECTING
    conn == ConnState.CONNECTED && connAgeMs in 0 until CONNECTED_FRESH_MS -> WidgetChip.CONNECTED
    conn == ConnState.UNKNOWN && cacheAgeMs != null && cacheAgeMs in 0 until FRESH_CACHE_MS -> WidgetChip.CONNECTED
    else -> WidgetChip.CONNECT
}

/** Milliseconds from [nowMs] until the chip would change by time alone (a believed "Bağlı" ages out), or null. */
internal fun chipAgeOutMs(conn: ConnSnapshot, cacheAtMs: Long?, nowMs: Long): Long? {
    val at = when {
        conn.state == ConnState.CONNECTED -> conn.atMs + CONNECTED_FRESH_MS
        conn.state == ConnState.UNKNOWN && cacheAtMs != null -> cacheAtMs + FRESH_CACHE_MS
        else -> return null
    }
    return (at - nowMs).takeIf { it > 0 }
}

/** Texts from the string resources, so [buildWidgetUi] stays free of Android and testable on the JVM. */
internal class WidgetLabels(
    val total: String,
    val social: String,
    /** A package type the app does not know by name. */
    val other: String = "",
    /** (line, percent left) -> spoken description of the progress bar. */
    val progressDescription: (String, Int) -> String,
    /** The language the numbers are written in (decimal comma or point). */
    val locale: Locale = DefaultFormatLocale,
)

internal sealed interface WidgetUi {
    /** Nothing cached (first run, profile switched): the whole widget just opens the app. */
    data object Empty : WidgetUi

    /** [updated] is the clock time of the fetch ("14:32"): unlike "3 dk önce" it is right whenever it is drawn. */
    data class Quota(
        val lines: List<Line>,
        val updated: String,
        val locked: Boolean,
        val status: WidgetStatus,
        val chip: WidgetChip,
    ) : WidgetUi

    /** [text] carries the package label ("Genel 12,4 / 32 GB"), [value] does not (the narrow widget). */
    data class Line(val text: String, val value: String, val fraction: Float, val description: String)
}

/** Pure mapping from the cache to what is drawn. */
internal fun buildWidgetUi(
    cache: WidgetCache?,
    status: WidgetStatus,
    labels: WidgetLabels,
    formatTime: (Long) -> String,
    conn: ConnSnapshot = ConnSnapshot(),
    nowMs: Long = 0L,
): WidgetUi {
    if (cache == null || cache.quotas.isEmpty()) return WidgetUi.Empty
    // Total first, then social media, then any other package; a package the portal did not send is simply not drawn.
    val lines = cache.quotas.sortedBy { it.type.ordinal }.map { pkg ->
        val label = when (pkg.type) {
            PackageType.TOTAL -> labels.total
            PackageType.SOCIAL_MEDIA -> labels.social
            PackageType.OTHER -> labels.other
        }
        val text = widgetLine(label, pkg, labels.locale)
        val fraction = quotaFraction(pkg)
        WidgetUi.Line(text, widgetValue(pkg, labels.locale), fraction, labels.progressDescription(text, (fraction * 100).toInt()))
    }
    return WidgetUi.Quota(lines, formatTime(cache.atMs), cache.locked, status, widgetChip(conn.state, nowMs - conn.atMs, status, cache.locked, nowMs - cache.atMs))
}

/**
 * Everything the widget shows, as one flow that the widget's composition collects: a change of any input
 * (a save, a lock, the selected profile, the connect status) redraws the live widget by itself, so it never
 * depends on a second update call reaching a session that already read its data. Locked means the *selected*
 * profile is locked.
 */
internal fun widgetUiFlow(
    cache: Flow<Pair<PortalState.LoggedIn, Long>?>,
    lockedIds: Flow<Set<String>>,
    selectedId: Flow<String?>,
    status: Flow<WidgetStatus>,
    labels: WidgetLabels,
    formatTime: (Long) -> String,
    conn: Flow<ConnSnapshot> = flowOf(ConnSnapshot()),
    clock: () -> Long = { 0L },
): Flow<WidgetUi> = combine(cache, lockedIds, selectedId, status, conn) { saved, locked, selected, st, c ->
    Inputs(saved?.let { (state, atMs) -> WidgetCache(state.quotas, atMs, selected != null && selected in locked) }, st, c)
}.transformLatest { inputs ->
    // Time alone can change the chip (a "Bağlı" ages out): draw now and once more when that happens.
    emit(buildWidgetUi(inputs.cache, inputs.status, labels, formatTime, inputs.conn, clock()))
    chipAgeOutMs(inputs.conn, inputs.cache?.atMs, clock())?.let { wait ->
        delay(wait)
        emit(buildWidgetUi(inputs.cache, inputs.status, labels, formatTime, inputs.conn, clock()))
    }
}.distinctUntilChanged()

private data class Inputs(val cache: WidgetCache?, val status: WidgetStatus, val conn: ConnSnapshot)
