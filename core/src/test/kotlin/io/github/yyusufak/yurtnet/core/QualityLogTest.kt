package io.github.yyusufak.yurtnet.core

import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QualityLogTest {
    private val min = 60_000L
    private val hour = 3_600_000L
    private val istanbul = ZoneId.of("Europe/Istanbul")

    private fun bucket(startMs: Long, count: Int, failures: Int, median: Int?, p90: Int? = median) =
        Bucket(startMs, count, failures, median, p90)

    /** [n] samples at the given local hour of 2026-12-01 in Istanbul, [failures] of them failed. */
    private fun hourSamples(h: Int, n: Int, failures: Int, latency: Int): List<Sample> {
        val start = ZonedDateTime.of(2026, 12, 1, h, 0, 0, 0, istanbul).toInstant().toEpochMilli()
        return (0 until n).map { i ->
            Sample(start + i * 60_000L, if (i < failures) null else latency)
        }
    }

    @Test fun bucketizeGroupsByFiveMinutes() {
        val day = 20_000L * 86_400_000L
        val buckets = QualityLog.bucketize(
            listOf(
                Sample(day + 1 * min, 40),
                Sample(day + 4 * min, 60),
                Sample(day + 6 * min, 100),
            ),
        )
        assertEquals(2, buckets.size)
        assertEquals(day, buckets[0].startMs)
        assertEquals(2, buckets[0].count)
        assertEquals(50, buckets[0].medianMs)
        assertEquals(day + QualityLog.BUCKET_MS, buckets[1].startMs)
        assertEquals(1, buckets[1].count)
        assertEquals(100, buckets[1].medianMs)
    }

    @Test fun bucketizeSortsAndAlignsToFloor() {
        val b = QualityLog.bucketize(listOf(Sample(601_000, 10), Sample(1_000, 10)))
        assertEquals(listOf(0L, 600_000L), b.map { it.startMs })
    }

    @Test fun failuresCounted() {
        val b = QualityLog.bucketize(listOf(Sample(0, 30), Sample(1_000, null), Sample(2_000, 50), Sample(3_000, null)))
            .single()
        assertEquals(4, b.count)
        assertEquals(2, b.failures)
        assertEquals(40, b.medianMs) // over the two successes only
    }

    @Test fun allFailedBucketHasNoLatency() {
        val b = QualityLog.bucketize(listOf(Sample(0, null), Sample(1_000, null))).single()
        assertEquals(2, b.failures)
        assertNull(b.medianMs)
        assertNull(b.p90Ms)
    }

    @Test fun p90IsNearestRank() {
        val samples = (1..10).map { Sample(it * 1_000L, it * 10) }
        assertEquals(90, QualityLog.bucketize(samples).single().p90Ms)
    }

    @Test fun pruneDropsOlderThanSevenDays() {
        val now = 10 * 24 * hour
        val old = bucket(now - QualityLog.KEEP_MS - QualityLog.BUCKET_MS, 1, 0, 10)
        val edge = bucket(now - QualityLog.KEEP_MS, 1, 0, 10)
        val fresh = bucket(now - hour, 1, 0, 10)
        assertEquals(listOf(edge, fresh), QualityLog.prune(listOf(old, edge, fresh), now))
    }

    @Test fun pruneDropsBucketsFromTheFuture() {
        val now = 10 * 24 * hour
        val soon = bucket(now + QualityLog.BUCKET_MS, 1, 0, 10) // the slice after the current one is tolerated
        val future = bucket(now + QualityLog.BUCKET_MS + 1, 1, 0, 10)
        val farFuture = bucket(now + 30 * 24 * hour, 1, 0, 10)
        assertEquals(listOf(soon), QualityLog.prune(listOf(soon, future, farFuture), now))
    }

    @Test fun mergeSameBucket() {
        val a = bucket(0, count = 3, failures = 0, median = 30, p90 = 40)
        val b = bucket(0, count = 1, failures = 0, median = 70, p90 = 70)
        val other = bucket(QualityLog.BUCKET_MS, 2, 1, 20)
        val merged = QualityLog.merge(listOf(other, a), listOf(b))
        assertEquals(2, merged.size)
        val m = merged[0]
        assertEquals(0L, m.startMs)
        assertEquals(4, m.count)
        assertEquals(0, m.failures)
        // count-weighted mean of medians: (30*3 + 70*1) / 4
        assertEquals(40, m.medianMs)
        assertEquals(47, m.p90Ms) // (40*3 + 70*1) / 4 = 47.5, floored
        assertEquals(other, merged[1])
    }

    @Test fun mergeWeighsBySuccessesAndKeepsFailures() {
        val a = bucket(0, count = 4, failures = 2, median = 100) // 2 successes
        val b = bucket(0, count = 2, failures = 1, median = 40) // 1 success
        val m = QualityLog.merge(listOf(a), listOf(b)).single()
        assertEquals(6, m.count)
        assertEquals(3, m.failures)
        assertEquals(80, m.medianMs) // (100*2 + 40*1) / 3
    }

    @Test fun mergeWithAllFailedSideKeepsOtherLatency() {
        val a = bucket(0, 2, 2, null)
        val b = bucket(0, 3, 0, 55)
        val m = QualityLog.merge(listOf(a), listOf(b)).single()
        assertEquals(5, m.count)
        assertEquals(2, m.failures)
        assertEquals(55, m.medianMs)
        assertNull(QualityLog.merge(listOf(a), listOf(a)).single().medianMs)
    }

    @Test fun summarizeOverBuckets() {
        val s = QualityLog.summarize(
            listOf(bucket(0, 3, 0, 30), bucket(QualityLog.BUCKET_MS, 2, 1, 90)),
        )
        assertEquals(5, s.count)
        assertEquals(1, s.failures)
        assertEquals(45, s.medianMs) // (30*3 + 90*1) / 4
        assertEquals(0, QualityLog.summarize(emptyList()).count)
        assertNull(QualityLog.summarize(emptyList()).medianMs)
    }

    @Test fun worstHoursRanksFailuresFirst() {
        // 21h: many failures, fast. 22h: no failures but very slow. 23h: some failures. 10h: fine.
        val samples = hourSamples(21, 10, failures = 5, latency = 20) +
            hourSamples(22, 10, failures = 0, latency = 900) +
            hourSamples(23, 10, failures = 2, latency = 30) +
            hourSamples(10, 10, failures = 0, latency = 25)
        val hours = QualityLog.worstHours(QualityLog.bucketize(samples), istanbul)
        assertEquals(listOf(21, 23, 22), hours)
    }

    @Test fun worstHoursBreaksTiesByMedianLatency() {
        val samples = hourSamples(8, 6, 0, 80) + hourSamples(9, 6, 0, 300) + hourSamples(12, 6, 0, 150) +
            hourSamples(15, 6, 0, 20)
        assertEquals(listOf(9, 12, 8), QualityLog.worstHours(QualityLog.bucketize(samples), istanbul))
    }

    @Test fun worstHoursIgnoresSparseHoursAndUsesTheZone() {
        val sparse = hourSamples(3, 2, failures = 2, latency = 10) // only 2 samples: ignored
        val ok = hourSamples(14, 5, 1, 50)
        assertEquals(listOf(14), QualityLog.worstHours(QualityLog.bucketize(sparse + ok), istanbul))
        // Same instants, UTC: Istanbul is UTC+3, so local 14h is 11h.
        assertEquals(listOf(11), QualityLog.worstHours(QualityLog.bucketize(sparse + ok), ZoneOffset.UTC))
        assertTrue(QualityLog.worstHours(emptyList(), istanbul).isEmpty())
    }

    @Test fun byHourHasAllTwentyFourHoursAndSumsTheDays() {
        val samples = hourSamples(21, 6, 2, 300) + hourSamples(5, 6, 0, 80)
        val hours = QualityLog.byHour(QualityLog.bucketize(samples), istanbul)
        assertEquals((0..23).toList(), hours.map { it.hour })
        assertEquals(6, hours[21].count)
        assertEquals(2, hours[21].failures)
        assertEquals(300, hours[21].medianMs)
        assertEquals(80, hours[5].medianMs)
        assertEquals(0, hours[12].count)
        assertNull(hours[12].medianMs)
        assertTrue(hours[5].enough)
        assertTrue(!hours[12].enough)
    }

    @Test fun bestHoursAreTheCalmOnesAndNeedEnoughProbes() {
        val samples = hourSamples(4, 6, 0, 90) + hourSamples(5, 6, 0, 60) + hourSamples(21, 6, 3, 400) +
            hourSamples(10, 1, 0, 10) // one lone probe is not evidence
        val best = QualityLog.bestHours(QualityLog.bucketize(samples), istanbul)
        assertEquals(listOf(5, 4, 21), best)
    }
}
