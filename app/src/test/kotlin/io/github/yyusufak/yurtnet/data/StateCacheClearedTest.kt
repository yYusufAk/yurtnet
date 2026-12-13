package io.github.yyusufak.yurtnet.data

import io.github.yyusufak.yurtnet.core.PackageType
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.core.QuotaPackage
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StateCacheClearedTest {
    private val state = PortalState.LoggedIn(
        "x",
        listOf(QuotaPackage(PackageType.TOTAL, 1000.0, 500.0, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), 1)),
    )

    @Test fun clearAnnouncesAfterTheCacheIsEmpty() = runTest(UnconfinedTestDispatcher()) {
        val cache = StateCache(MemoryDataStore())
        cache.save(state, 1L)
        val seenInCache = mutableListOf<Any?>()
        val job = launch {
            cache.cleared.collect { seenInCache += cache.last().first() }
        }
        cache.clear()
        job.cancel()
        assertEquals(1, seenInCache.size) // the widget re-reads the cache when this fires: it must already be empty
        assertNull(seenInCache.single())
    }

    @Test fun saveDoesNotAnnounceAClear() = runTest(UnconfinedTestDispatcher()) {
        val cache = StateCache(MemoryDataStore())
        val seen = mutableListOf<Unit>()
        val job = launch { cache.cleared.toList(seen) }
        cache.save(state, 1L)
        job.cancel()
        assertEquals(0, seen.size)
    }
}
