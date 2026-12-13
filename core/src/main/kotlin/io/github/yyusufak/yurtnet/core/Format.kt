package io.github.yyusufak.yurtnet.core

import java.text.DecimalFormatSymbols
import java.util.Locale

private const val MB_PER_GB = 1024.0

/** The locale the formatters assume when none is given (the app's base language). */
val DefaultFormatLocale: Locale = Locale.forLanguageTag("tr-TR")

/** The unit labels [formatDuration] writes; the app builds one from its string resources so each language has its own. */
data class DurationUnits(val day: String, val hour: String, val minute: String, val second: String) {
    companion object {
        val TURKISH = DurationUnits(day = "gün", hour = "sa", minute = "dk", second = "sn")
        val ENGLISH = DurationUnits(day = "d", hour = "h", minute = "min", second = "s")
    }
}

/** Writes the two largest units and skips zero ones: "1 gün 2 sa", "2 sa 13 dk", "45 sn" (or "1 d 2 h" with [DurationUnits.ENGLISH]). */
fun formatDuration(seconds: Long, units: DurationUnits = DurationUnits.TURKISH): String {
    val total = seconds.coerceAtLeast(0)
    val parts = listOf(
        total / 86_400 to units.day,
        total % 86_400 / 3_600 to units.hour,
        total % 3_600 / 60 to units.minute,
        total % 60 to units.second,
    )
    val first = parts.indexOfFirst { it.first > 0 }
    if (first < 0) return "0 ${units.second}"
    return parts.drop(first).take(2)
        .filter { it.first > 0 }
        .joinToString(" ") { "${it.first} ${it.second}" }
}

/** 1024 MB = 1 GB; GB gets one decimal with the [locale]'s separator: "422 MB", "1,8 GB" (Turkish), "1.8 GB" (English). */
fun formatMegabytes(mb: Double, locale: Locale = DefaultFormatLocale): String {
    val rounded = Math.round(mb)
    if (rounded < MB_PER_GB) return "$rounded MB"
    return String.format(locale, "%.1f", mb / MB_PER_GB) + " GB"
}

/** The decimal separator of [locale] ("," for Turkish, "." for English). */
internal fun decimalSeparator(locale: Locale): String = DecimalFormatSymbols.getInstance(locale).decimalSeparator.toString()
