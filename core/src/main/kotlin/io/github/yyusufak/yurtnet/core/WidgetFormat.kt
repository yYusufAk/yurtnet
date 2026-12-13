package io.github.yyusufak.yurtnet.core

import java.util.Locale

private const val MB_PER_GB = 1024.0

/** Gigabytes with one decimal and a comma, without a trailing ",0": "12,4", "32". */
private fun gigabytes(mb: Double): String {
    val text = String.format(Locale.ROOT, "%.1f", (mb / MB_PER_GB).coerceAtLeast(0.0)).replace('.', ',')
    return text.removeSuffix(",0")
}

/**
 * The widget's one line per package: "Genel 12,4 / 32 GB" (remaining / total, the unit written once). The
 * [label] comes from the string resources ("Genel", "Sosyal"); everything else is plain arithmetic.
 */
fun widgetLine(label: String, pkg: QuotaPackage): String =
    "$label ${gigabytes(pkg.remainingMb)} / ${gigabytes(pkg.totalMb)} GB"

/** Share of the package still left for a progress bar: 0 when there is no total, never outside 0..1. */
fun quotaFraction(pkg: QuotaPackage): Float =
    if (pkg.totalMb > 0) (pkg.remainingMb / pkg.totalMb).toFloat().coerceIn(0f, 1f) else 0f

/**
 * "3 dk" for "3 dk önce": the largest unit of [formatDuration] only (the widget is not redrawn every second);
 * null while the data is under a minute old (the caller says "Az önce").
 */
fun elapsedLabel(seconds: Long): String? =
    if (seconds < 60) null else formatDuration(seconds).split(' ').take(2).joinToString(" ")
