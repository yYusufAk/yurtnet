package io.github.yyusufak.yurtnet.ui.quality

import java.time.Instant
import java.time.ZoneId
import java.text.NumberFormat
import java.util.Locale

private val Turkish: Locale = Locale.forLanguageTag("tr-TR")

/**
 * A ratio (0..1) as a percentage in the [locale]'s own notation: "%3", "%3,5", "%0,4" in Turkish (sign first),
 * "3%", "3.5%", "0.4%" in English; one decimal below 10 %. Between 0 and 0.1 % it reads "<%0,1" / "<0.1%" so a few
 * failures never look like none.
 */
fun formatPercent(ratio: Double, locale: Locale = Turkish): String {
    val pct = ratio * 100
    if (pct > 0 && pct < 0.1) return "<" + percent(0.001, 1, locale)
    return percent(ratio, if (pct >= 9.95) 0 else 1, locale)
}

private fun percent(ratio: Double, decimals: Int, locale: Locale): String =
    NumberFormat.getPercentInstance(locale).apply {
        minimumFractionDigits = 0
        maximumFractionDigits = decimals
        roundingMode = java.math.RoundingMode.HALF_UP
    }.format(ratio)

/** Median probe latency of the last 24 hours in [all] (stored and pending slices), or null when there is none. */
fun dayMedianLatencyMs(all: List<io.github.yyusufak.yurtnet.core.Bucket>, nowMs: Long): Int? {
    val week = io.github.yyusufak.yurtnet.core.QualityLog.prune(all, nowMs)
    val dayStart = nowMs - 24 * 3_600_000L
    val day = week.filter { it.startMs + io.github.yyusufak.yurtnet.core.QualityLog.BUCKET_MS > dayStart && it.startMs <= nowMs }
    return io.github.yyusufak.yurtnet.core.QualityLog.summarize(day).medianMs
}

/** The chart's top value: 50, 100, 200, 500, 1000, 2000, ... the smallest of these that holds [maxMs]. */
fun niceAxisMax(maxMs: Int): Int {
    var unit = 10
    while (true) {
        for (m in intArrayOf(5, 10, 20, 50)) {
            val candidate = unit * m
            if (candidate >= maxMs) return candidate
        }
        unit *= 10
    }
}

/** Instants in (startMs, endMs] that are full hours of the day divisible by [stepHours] in [zone]. */
fun hourTicks(startMs: Long, endMs: Long, zone: ZoneId, stepHours: Int = 6): List<Long> {
    var t = Instant.ofEpochMilli(startMs).atZone(zone).truncatedTo(java.time.temporal.ChronoUnit.HOURS)
    val out = ArrayList<Long>()
    while (t.toInstant().toEpochMilli() <= endMs) {
        val ms = t.toInstant().toEpochMilli()
        if (ms > startMs && t.hour % stepHours == 0) out += ms
        t = t.plusHours(1)
    }
    return out
}
