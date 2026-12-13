package io.github.yyusufak.yurtnet.widget

import io.github.yyusufak.yurtnet.core.PackageType
import io.github.yyusufak.yurtnet.core.QuotaPackage
import io.github.yyusufak.yurtnet.core.elapsedLabel
import io.github.yyusufak.yurtnet.core.quotaFraction
import io.github.yyusufak.yurtnet.core.widgetLine

/** What the widget reads from disk: the cached quota, when it was fetched, and whether the profile is locked. */
internal data class WidgetCache(val quotas: List<QuotaPackage>, val atMs: Long, val locked: Boolean)

/** Texts from the string resources, so [buildWidgetUi] stays free of Android and testable on the JVM. */
internal class WidgetLabels(
    val total: String,
    val social: String,
    val justNow: String,
    /** "3 dk" -> "3 dk önce". */
    val ago: (String) -> String,
    /** (line, percent left) -> spoken description of the progress bar. */
    val progressDescription: (String, Int) -> String,
)

internal sealed interface WidgetUi {
    /** Nothing cached (first run, profile switched): the whole widget just opens the app. */
    data object Empty : WidgetUi

    class Quota(val lines: List<Line>, val ago: String, val locked: Boolean) : WidgetUi

    class Line(val text: String, val fraction: Float, val description: String)
}

/** Pure mapping from the cache to what is drawn; the clock is passed in. */
internal fun buildWidgetUi(cache: WidgetCache?, nowMs: Long, labels: WidgetLabels): WidgetUi {
    if (cache == null || cache.quotas.isEmpty()) return WidgetUi.Empty
    // Total first, then social media; a package the portal did not send is simply not drawn.
    val lines = cache.quotas.sortedBy { if (it.type == PackageType.TOTAL) 0 else 1 }.map { pkg ->
        val text = widgetLine(if (pkg.type == PackageType.TOTAL) labels.total else labels.social, pkg)
        val fraction = quotaFraction(pkg)
        WidgetUi.Line(text, fraction, labels.progressDescription(text, (fraction * 100).toInt()))
    }
    val seconds = ((nowMs - cache.atMs) / 1000).coerceAtLeast(0)
    val ago = elapsedLabel(seconds)?.let(labels.ago) ?: labels.justNow
    return WidgetUi.Quota(lines, ago, cache.locked)
}
