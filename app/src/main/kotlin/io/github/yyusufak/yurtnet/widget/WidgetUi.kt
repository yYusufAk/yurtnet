package io.github.yyusufak.yurtnet.widget

import io.github.yyusufak.yurtnet.core.PackageType
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.core.QuotaPackage
import io.github.yyusufak.yurtnet.core.quotaFraction
import io.github.yyusufak.yurtnet.core.widgetLine
import io.github.yyusufak.yurtnet.core.widgetValue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** What the widget reads from disk: the cached quota, when it was fetched, and whether the profile is locked. */
internal data class WidgetCache(val quotas: List<QuotaPackage>, val atMs: Long, val locked: Boolean)

/** What the last tap on Bağlan is doing or did; held in memory by the container and cleared after a while. */
enum class WidgetStatus { IDLE, CONNECTING, NOT_ON_GSB, DEVICE_LIMIT, FAILED }

/** Texts from the string resources, so [buildWidgetUi] stays free of Android and testable on the JVM. */
internal class WidgetLabels(
    val total: String,
    val social: String,
    /** (line, percent left) -> spoken description of the progress bar. */
    val progressDescription: (String, Int) -> String,
)

internal sealed interface WidgetUi {
    /** Nothing cached (first run, profile switched): the whole widget just opens the app. */
    data object Empty : WidgetUi

    /** [updated] is the clock time of the fetch ("14:32"): unlike "3 dk önce" it is right whenever it is drawn. */
    data class Quota(val lines: List<Line>, val updated: String, val locked: Boolean, val status: WidgetStatus) : WidgetUi

    /** [text] carries the package label ("Genel 12,4 / 32 GB"), [value] does not (the narrow widget). */
    data class Line(val text: String, val value: String, val fraction: Float, val description: String)
}

/** Pure mapping from the cache to what is drawn. */
internal fun buildWidgetUi(
    cache: WidgetCache?,
    status: WidgetStatus,
    labels: WidgetLabels,
    formatTime: (Long) -> String,
): WidgetUi {
    if (cache == null || cache.quotas.isEmpty()) return WidgetUi.Empty
    // Total first, then social media; a package the portal did not send is simply not drawn.
    val lines = cache.quotas.sortedBy { if (it.type == PackageType.TOTAL) 0 else 1 }.map { pkg ->
        val text = widgetLine(if (pkg.type == PackageType.TOTAL) labels.total else labels.social, pkg)
        val fraction = quotaFraction(pkg)
        WidgetUi.Line(text, widgetValue(pkg), fraction, labels.progressDescription(text, (fraction * 100).toInt()))
    }
    return WidgetUi.Quota(lines, formatTime(cache.atMs), cache.locked, status)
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
): Flow<WidgetUi> = combine(cache, lockedIds, selectedId, status) { saved, locked, selected, st ->
    val widgetCache = saved?.let { (state, atMs) -> WidgetCache(state.quotas, atMs, selected != null && selected in locked) }
    buildWidgetUi(widgetCache, st, labels, formatTime)
}.distinctUntilChanged()
