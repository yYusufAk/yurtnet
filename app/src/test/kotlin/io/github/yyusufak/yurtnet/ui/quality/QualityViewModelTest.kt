package io.github.yyusufak.yurtnet.ui.quality

import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.Bucket
import io.github.yyusufak.yurtnet.core.QualityLog
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QualityViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private val zone = ZoneId.of("Europe/Istanbul")
    private val now = ZonedDateTime.of(2026, 12, 10, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val hour = 3_600_000L

    private fun bucket(agoMs: Long, count: Int = 4, failures: Int = 0, median: Int? = 40) =
        Bucket((now - agoMs) / QualityLog.BUCKET_MS * QualityLog.BUCKET_MS, count, failures, median, median)

    private fun vm(
        clear: suspend () -> Unit = {},
        data: () -> List<Bucket>,
    ) = QualityViewModel(load = { data() }, clear = clear, clock = { now }, zone = zone)

    @Test fun emptyHistoryShowsTheEmptyState() = runTest {
        val v = vm { emptyList() }
        advanceUntilIdle()
        assertTrue(v.ui.value.showEmptyState)
        assertFalse(vm { emptyList() }.ui.value.showEmptyState) // not before the first load finishes
    }

    @Test fun lastDayAndWeekAreSummarisedSeparately() = runTest {
        val data = listOf(
            bucket(3 * 24 * hour, count = 10, failures = 5, median = 300), // older than a day
            bucket(2 * hour, count = 4, failures = 0, median = 40),
            bucket(1 * hour, count = 4, failures = 1, median = 60),
        )
        val v = vm { data }
        advanceUntilIdle()
        val s = v.ui.value
        assertEquals(2, s.dayBuckets.size)
        assertEquals(8, s.dayCount)
        assertEquals(1, s.dayFailures)
        assertEquals(48, s.dayMedianMs) // success-weighted: (40*4 + 60*3) / 7
        assertEquals(18, s.weekCount)
        assertEquals(6, s.weekFailures)
        assertEquals(now - 24 * hour, s.windowStartMs)
        assertEquals(now, s.windowEndMs)
        assertFalse(s.showEmptyState)
    }

    @Test fun worstHoursComeFromTheWholeWeek() = runTest {
        // Local 20:00 on an earlier day, mostly failing.
        val evening = ZonedDateTime.of(2026, 12, 7, 20, 0, 0, 0, zone).toInstant().toEpochMilli()
        val data = listOf(Bucket(evening, 6, 5, 90, 90), bucket(hour))
        val v = vm { data }
        advanceUntilIdle()
        assertEquals(20, v.ui.value.worstHours.first())
    }

    @Test fun loadFailureShowsAMessage() = runTest {
        val v = QualityViewModel(load = { error("disk") }, clear = {}, clock = { now }, zone = zone)
        advanceUntilIdle()
        assertEquals(R.string.msg_quality_failed, v.ui.value.message)
        assertFalse(v.ui.value.showEmptyState)
    }

    @Test fun clearEmptiesTheScreen() = runTest {
        var data = listOf(bucket(hour))
        val v = vm(clear = { data = emptyList() }) { data }
        advanceUntilIdle()
        assertFalse(v.ui.value.showEmptyState)
        v.clearHistory()
        advanceUntilIdle()
        assertTrue(v.ui.value.showEmptyState)
        assertNull(v.ui.value.message)
    }

    @Test fun clearFailureShowsAMessageAndKeepsData() = runTest {
        val v = vm(clear = { error("disk") }) { listOf(bucket(hour)) }
        advanceUntilIdle()
        v.clearHistory()
        advanceUntilIdle()
        assertEquals(R.string.msg_quality_clear_failed, v.ui.value.message)
        assertEquals(1, v.ui.value.weekBucketCount)
    }

    @Test fun percentFormatting() {
        assertEquals("%0", formatPercent(0.0))
        assertEquals("%0,4", formatPercent(0.004))
        assertEquals("<%0,1", formatPercent(0.0004))
        assertEquals("%0,1", formatPercent(0.001))
        assertEquals("%3", formatPercent(0.03))
        assertEquals("%3,5", formatPercent(0.035))
        assertEquals("%12", formatPercent(0.123))
        assertEquals("%100", formatPercent(1.0))
        // English: sign last, decimal point, same boundaries
        val en = java.util.Locale.US
        assertEquals("0%", formatPercent(0.0, en))
        assertEquals("0.4%", formatPercent(0.004, en))
        assertEquals("<0.1%", formatPercent(0.0004, en))
        assertEquals("3%", formatPercent(0.03, en))
        assertEquals("3.5%", formatPercent(0.035, en))
        assertEquals("10%", formatPercent(0.0996, en))
        assertEquals("100%", formatPercent(1.0, en))
    }

    @Test fun axisMaxIsANiceRoundNumber() {
        assertEquals(50, niceAxisMax(0))
        assertEquals(50, niceAxisMax(48))
        assertEquals(100, niceAxisMax(51))
        assertEquals(200, niceAxisMax(120))
        assertEquals(500, niceAxisMax(260))
        assertEquals(1000, niceAxisMax(501))
        assertEquals(2000, niceAxisMax(1001))
    }

    @Test fun hourTicksFallOnLocalSixHourMarks() {
        val ticks = hourTicks(now - 24 * hour, now, zone)
        assertEquals(listOf(18, 0, 6, 12), ticks.map { ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(it), zone).hour })
        assertTrue(ticks.all { it in (now - 24 * hour)..now })
    }
}
