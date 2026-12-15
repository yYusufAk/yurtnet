package io.github.yyusufak.yurtnet.core

/** Megabits per second (decimal: 1 Mbit = 1 000 000 bit) for [bytes] moved in [nanos]; 0 when no time passed. */
fun mbps(bytes: Long, nanos: Long): Double {
    if (nanos <= 0) return 0.0
    return bytes * 8.0 / 1_000_000.0 / (nanos / 1_000_000_000.0)
}

/** Median of the samples (mean of the two middle ones for an even count); 0 for none. */
fun medianMs(samples: List<Int>): Int {
    if (samples.isEmpty()) return 0
    val sorted = samples.sorted()
    val mid = sorted.size / 2
    return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
}

private val SERVER_TIME = Regex("""cfSpeed\w*\s*;\s*dur\s*=\s*([0-9.]+)""")

/**
 * Milliseconds the speed server says it spent on a request itself (Cloudflare's `Server-Timing: cfSpeedEdge;dur=3,
 * cfSpeedWorker;dur=63`), summed over every value of the header. A ping must not count that: it is work on their
 * side, not the network (their own test subtracts it too). 0 when the header is missing or unreadable.
 */
fun serverTimeMs(serverTimingHeaders: List<String>): Int =
    serverTimingHeaders.sumOf { header -> SERVER_TIME.findAll(header).sumOf { it.groupValues[1].toDoubleOrNull() ?: 0.0 } }.toInt()
