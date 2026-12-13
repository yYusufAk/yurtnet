package io.github.yyusufak.yurtnet.widget

import io.github.yyusufak.yurtnet.core.PackageType
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.core.QuotaPackage
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetUiTest {
    private val labels = WidgetLabels(
        total = "Genel",
        social = "Sosyal",
        progressDescription = { line, percent -> "$line, yüzde $percent kaldı" },
    )
    private val time: (Long) -> String = { "t$it" }

    private fun pkg(type: PackageType, totalGb: Int, remainingGb: Double) = QuotaPackage(
        type, totalGb * 1024.0, remainingGb * 1024.0, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), 3600,
    )

    private val total = pkg(PackageType.TOTAL, 32, 12.4)
    private val social = pkg(PackageType.SOCIAL_MEDIA, 5, 3.0)

    private fun ui(cache: WidgetCache?, status: WidgetStatus = WidgetStatus.IDLE) = buildWidgetUi(cache, status, labels, time)

    @Test fun noCacheIsTheEmptyState() {
        assertEquals(WidgetUi.Empty, ui(null))
    }

    @Test fun cacheWithoutPackagesIsTheEmptyState() {
        assertEquals(WidgetUi.Empty, ui(WidgetCache(emptyList(), atMs = 0, locked = false)))
    }

    @Test fun cachedQuotaGivesOneLinePerPackageTotalFirst() {
        val q = ui(WidgetCache(listOf(social, total), atMs = 42, locked = false)) as WidgetUi.Quota
        assertEquals(listOf("Genel 12,4 / 32 GB", "Sosyal 3 / 5 GB"), q.lines.map { it.text })
        assertEquals(listOf("12,4 / 32 GB", "3 / 5 GB"), q.lines.map { it.value })
        assertEquals(12.4f / 32f, q.lines[0].fraction, 0.001f)
        assertEquals(0.6f, q.lines[1].fraction, 0.001f)
        assertEquals("Genel 12,4 / 32 GB, yüzde 38 kaldı", q.lines[0].description)
        assertEquals("t42", q.updated) // absolute time of the fetch: it never goes stale like "az önce"
        assertFalse(q.locked)
        assertEquals(WidgetStatus.IDLE, q.status)
    }

    @Test fun lockedProfileAndStatusAreCarriedThrough() {
        val q = ui(WidgetCache(listOf(total), atMs = 0, locked = true), WidgetStatus.CONNECTING) as WidgetUi.Quota
        assertTrue(q.locked)
        assertEquals(WidgetStatus.CONNECTING, q.status)
    }

    // The flow is what the composition collects: every input change must reach the drawn model.

    private fun state(vararg p: QuotaPackage) = PortalState.LoggedIn("x", p.toList())

    @Test fun flowFollowsEveryInput() = runTest(UnconfinedTestDispatcher()) {
        val cache = MutableStateFlow<Pair<PortalState.LoggedIn, Long>?>(state(total) to 1L)
        val locked = MutableStateFlow(emptySet<String>())
        val selected = MutableStateFlow<String?>("a")
        val status = MutableStateFlow(WidgetStatus.IDLE)
        val seen = mutableListOf<WidgetUi>()
        val job = launch { widgetUiFlow(cache, locked, selected, status, labels, time).toList(seen) }

        assertEquals(1, seen.size)
        assertFalse((seen.last() as WidgetUi.Quota).locked)

        cache.value = state(total, social) to 2L // a fresh save within seconds of the previous one still shows
        assertEquals(2, (seen.last() as WidgetUi.Quota).lines.size)
        assertEquals("t2", (seen.last() as WidgetUi.Quota).updated)

        locked.value = setOf("a")
        assertTrue((seen.last() as WidgetUi.Quota).locked)

        selected.value = "b" // another profile is selected: its lock is what counts
        assertFalse((seen.last() as WidgetUi.Quota).locked)

        status.value = WidgetStatus.CONNECTING
        assertEquals(WidgetStatus.CONNECTING, (seen.last() as WidgetUi.Quota).status)

        cache.value = null // profile switch emptied the cache
        assertEquals(WidgetUi.Empty, seen.last())
        job.cancel()
    }

    @Test fun flowSkipsRepeatsOfTheSameModel() = runTest(UnconfinedTestDispatcher()) {
        val cache = MutableStateFlow<Pair<PortalState.LoggedIn, Long>?>(state(total) to 1L)
        val status = MutableStateFlow(WidgetStatus.IDLE)
        val seen = mutableListOf<WidgetUi>()
        val job = launch {
            widgetUiFlow(cache, flowOf(emptySet()), flowOf("a"), status, labels, time).toList(seen)
        }
        cache.value = state(total) to 1L // DataStore re-emits on any key change: same quota, nothing to redraw
        status.value = WidgetStatus.IDLE
        assertEquals(1, seen.size)
        job.cancel()
    }

    @Test fun nothingSelectedIsNotLocked() = runTest(UnconfinedTestDispatcher()) {
        val seen = mutableListOf<WidgetUi>()
        widgetUiFlow(flowOf(state(total) to 1L), flowOf(setOf("a")), flowOf(null), flowOf(WidgetStatus.IDLE), labels, time)
            .toList(seen)
        assertFalse((seen.single() as WidgetUi.Quota).locked)
    }
}
