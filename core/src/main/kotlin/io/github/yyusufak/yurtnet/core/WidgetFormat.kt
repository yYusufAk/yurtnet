package io.github.yyusufak.yurtnet.core

import java.util.Locale

private const val MB_PER_GB = 1024.0

/** Gigabytes with one decimal in the [locale]'s notation, without a trailing zero decimal: "12,4", "32" (Turkish); "12.4", "32" (English). */
private fun gigabytes(mb: Double, locale: Locale): String {
    val text = String.format(locale, "%.1f", (mb / MB_PER_GB).coerceAtLeast(0.0))
    return text.removeSuffix(decimalSeparator(locale) + "0")
}

/** "12,4 / 32 GB": remaining / total, the unit written once (the narrow 2x1 widget drops the label). */
fun widgetValue(pkg: QuotaPackage, locale: Locale = DefaultFormatLocale): String =
    "${gigabytes(pkg.remainingMb, locale)} / ${gigabytes(pkg.totalMb, locale)} GB"

/**
 * The widget's one line per package: "Genel 12,4 / 32 GB". The [label] comes from the string resources
 * ("Genel", "Sosyal"); everything else is plain arithmetic.
 */
fun widgetLine(label: String, pkg: QuotaPackage, locale: Locale = DefaultFormatLocale): String =
    "$label ${widgetValue(pkg, locale)}"

/** Share of the package still left for a progress bar: 0 when there is no total, never outside 0..1. */
fun quotaFraction(pkg: QuotaPackage): Float =
    if (pkg.totalMb > 0) (pkg.remainingMb / pkg.totalMb).toFloat().coerceIn(0f, 1f) else 0f
