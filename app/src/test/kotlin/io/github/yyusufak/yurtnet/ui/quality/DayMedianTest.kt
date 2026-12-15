package io.github.yyusufak.yurtnet.ui.quality

import io.github.yyusufak.yurtnet.core.Bucket
import io.github.yyusufak.yurtnet.core.QualityLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DayMedianTest {
    private val now = 10L * 24 * 3_600_000
    private fun bucket(agoMs: Long, count: Int, median: Int?) =
        Bucket((now - agoMs) / QualityLog.BUCKET_MS * QualityLog.BUCKET_MS, count, 0, median, median)

    @Test fun noDataIsNull() = assertNull(dayMedianLatencyMs(emptyList(), now))

    @Test fun onlyTheLastDayCounts() {
        val old = bucket(3 * 24 * 3_600_000L, 10, 5_000) // three days ago: not part of the day
        val recent = bucket(2 * 3_600_000L, 10, 120)
        assertEquals(120, dayMedianLatencyMs(listOf(old, recent), now))
    }
}
