package io.github.yyusufak.yurtnet.core

import java.time.Instant
import java.time.ZoneId

/** One connectivity probe: [latencyMs] is null when it failed. */
data class Sample(val atMs: Long, val latencyMs: Int?)

/**
 * All samples of one 5-minute slice. [medianMs] and [p90Ms] describe the successful probes only (null when
 * none succeeded); [count] includes the failed ones.
 */
data class Bucket(val startMs: Long, val count: Int, val failures: Int, val medianMs: Int?, val p90Ms: Int?)

/** One hour of the day (0-23) over all the days kept: probes, failures and the typical (median) latency. */
data class HourStat(val hour: Int, val count: Int, val failures: Int, val medianMs: Int?) {
    /** Enough probes to say anything about this hour. */
    val enough: Boolean get() = count >= QualityLog.MIN_HOUR_SAMPLES
    val failureRatio: Double get() = if (count == 0) 0.0 else failures.toDouble() / count
}

/** Totals over many buckets. */
data class QualitySummary(val count: Int, val failures: Int, val medianMs: Int?)

/** Pure bookkeeping of the connection-quality history; storage lives in the app. */
object QualityLog {
    const val BUCKET_MS = 300_000L
    const val KEEP_MS = 7 * 24 * 3_600_000L

    /** An hour of the day with fewer probes than this is too thin to be called bad. */
    const val MIN_HOUR_SAMPLES = 3
    private const val WORST_COUNT = 3

    /** 5-minute slices, oldest first; `startMs = floor(atMs / BUCKET_MS) * BUCKET_MS`. */
    fun bucketize(samples: List<Sample>): List<Bucket> =
        samples.groupBy { Math.floorDiv(it.atMs, BUCKET_MS) * BUCKET_MS }
            .toSortedMap()
            .map { (start, group) ->
                val latencies = group.mapNotNull { it.latencyMs }.sorted()
                Bucket(
                    startMs = start,
                    count = group.size,
                    failures = group.size - latencies.size,
                    medianMs = if (latencies.isEmpty()) null else medianMs(latencies),
                    // Nearest rank: the smallest value with at least 90 % of the samples at or below it.
                    p90Ms = if (latencies.isEmpty()) null else latencies[(latencies.size * 9 + 9) / 10 - 1],
                )
            }

    /**
     * Drops the slices that started more than [KEEP_MS] before [nowMs], and those that start more than one slice
     * in its future (the clock was set back or a bad sample got in): they would otherwise never age out.
     */
    fun prune(buckets: List<Bucket>, nowMs: Long): List<Bucket> =
        buckets.filter { it.startMs >= nowMs - KEEP_MS && it.startMs <= nowMs + BUCKET_MS }

    /**
     * Slices with the same start are combined, the result is sorted by start. Counts and failures add up.
     * The exact median of a union cannot be recovered from the two medians, so [Bucket.medianMs] and
     * [Bucket.p90Ms] are approximated by the mean of both sides weighted by their number of successful probes
     * (a side without latency does not take part). Good enough for 5-minute slices of a few samples each.
     */
    fun merge(old: List<Bucket>, new: List<Bucket>): List<Bucket> =
        (old + new).groupBy { it.startMs }
            .toSortedMap()
            .map { (_, group) -> group.reduce(::combine) }

    /** Totals over [buckets]; the median is the success-weighted mean of the slices' medians. */
    fun summarize(buckets: List<Bucket>): QualitySummary = QualitySummary(
        count = buckets.sumOf { it.count },
        failures = buckets.sumOf { it.failures },
        medianMs = weighted(buckets.map { (it.count - it.failures) to it.medianMs }),
    )

    /**
     * Up to three hours of the day (0-23 in [zone]), worst first: highest failure ratio, then highest median
     * latency, then the earlier hour. Hours with fewer than [MIN_HOUR_SAMPLES] probes are ignored.
     */
    fun worstHours(buckets: List<Bucket>, zone: ZoneId): List<Int> =
        buckets.groupBy { Instant.ofEpochMilli(it.startMs).atZone(zone).hour }
            .mapValues { summarize(it.value) }
            .filterValues { it.count >= MIN_HOUR_SAMPLES }
            .entries
            .sortedWith(
                compareByDescending<Map.Entry<Int, QualitySummary>> { it.value.failures.toDouble() / it.value.count }
                    .thenByDescending { it.value.medianMs ?: -1 }
                    .thenBy { it.key },
            )
            .take(WORST_COUNT)
            .map { it.key }

    /** All 24 hours of the day in [zone], from 0 to 23; an hour without probes has count 0 and no latency. */
    fun byHour(buckets: List<Bucket>, zone: ZoneId): List<HourStat> {
        val groups = buckets.groupBy { Instant.ofEpochMilli(it.startMs).atZone(zone).hour }
        return (0..23).map { h ->
            val t = summarize(groups[h].orEmpty())
            HourStat(h, t.count, t.failures, t.medianMs)
        }
    }

    /**
     * Up to three hours of the day where the connection was best: lowest failure ratio, then lowest latency, then
     * the earlier hour. Only hours with enough probes and a latency take part.
     */
    fun bestHours(buckets: List<Bucket>, zone: ZoneId): List<Int> =
        byHour(buckets, zone)
            .filter { it.enough && it.medianMs != null }
            .sortedWith(compareBy<HourStat> { it.failureRatio }.thenBy { it.medianMs }.thenBy { it.hour })
            .take(WORST_COUNT)
            .map { it.hour }

    private fun combine(a: Bucket, b: Bucket): Bucket {
        val sa = a.count - a.failures
        val sb = b.count - b.failures
        return Bucket(
            startMs = a.startMs,
            count = a.count + b.count,
            failures = a.failures + b.failures,
            medianMs = weighted(listOf(sa to a.medianMs, sb to b.medianMs)),
            p90Ms = weighted(listOf(sa to a.p90Ms, sb to b.p90Ms)),
        )
    }

    /** Weighted mean (rounded down) of the values that exist and have weight; null when none do. */
    private fun weighted(parts: List<Pair<Int, Int?>>): Int? {
        var weight = 0L
        var sum = 0L
        for ((w, v) in parts) {
            if (v == null || w <= 0) continue
            weight += w
            sum += w.toLong() * v
        }
        return if (weight == 0L) null else (sum / weight).toInt()
    }
}
