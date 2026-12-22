package io.github.yyusufak.yurtnet.notify

import io.github.yyusufak.yurtnet.core.AlertKind
import io.github.yyusufak.yurtnet.core.PackageType
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.core.QuotaAlert
import io.github.yyusufak.yurtnet.core.QuotaPackage
import io.github.yyusufak.yurtnet.data.MemoryDataStore
import io.github.yyusufak.yurtnet.data.SavedQuota
import io.github.yyusufak.yurtnet.data.SentAlerts
import io.github.yyusufak.yurtnet.data.StateCache
import java.time.LocalDate
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuotaNotifierTest {
    private val end = LocalDate.of(2026, 12, 31)

    private fun state(remaining: Double, end: LocalDate = this.end, socialRemaining: Double = 100.0) =
        PortalState.LoggedIn(
            "x",
            listOf(
                QuotaPackage(PackageType.TOTAL, 30 * 1024.0, remaining, LocalDate.of(2026, 12, 1), end, 1),
                QuotaPackage(PackageType.SOCIAL_MEDIA, 500.0, socialRemaining, LocalDate.of(2026, 12, 1), end, 1),
            ),
        )

    private fun saved(s: PortalState.LoggedIn, profile: String? = "a") = SavedQuota(profile, s)

    private class Fixture(var enabled: Boolean = true, var canPost: Boolean = true) {
        var threshold = 5
        val sent = SentAlerts(MemoryDataStore())
        val shown = mutableListOf<QuotaAlert>()
        val notifier = QuotaNotifier(
            enabled = { enabled },
            thresholdGb = { threshold },
            sent = sent,
            show = { a -> canPost.also { if (it) shown += a } },
        )
    }

    @Test fun showsOnceThenRemembers() = runTest {
        val f = Fixture()
        f.notifier.onQuota(saved(state(150.0)))
        f.notifier.onQuota(saved(state(140.0)))
        assertEquals(listOf(AlertKind.GENERAL_LOW), f.shown.map { it.kind })
    }

    @Test fun loweringTheThresholdAlertsAgain() = runTest {
        val f = Fixture()
        f.notifier.onQuota(saved(state(150.0)))
        f.threshold = 1
        f.notifier.onQuota(saved(state(150.0)))
        f.notifier.onQuota(saved(state(100.0)))
        assertEquals(2, f.shown.size)
    }

    @Test fun socialEmptyAlerts() = runTest {
        val f = Fixture()
        f.notifier.onQuota(saved(state(20 * 1024.0, socialRemaining = 0.0)))
        assertEquals(listOf(AlertKind.SOCIAL_EMPTY), f.shown.map { it.kind })
    }

    @Test fun switchedOffShowsNothingAndRemembersNothing() = runTest {
        val f = Fixture(enabled = false)
        f.notifier.onQuota(saved(state(20.0)))
        assertTrue(f.shown.isEmpty())
        assertTrue(f.sent.keys("a").isEmpty())
        f.enabled = true
        f.notifier.onQuota(saved(state(20.0)))
        assertEquals(1, f.shown.size)
    }

    @Test fun deniedNotificationsAreSkippedAndNotRemembered() = runTest {
        val f = Fixture(canPost = false)
        f.notifier.onQuota(saved(state(20.0)))
        assertTrue(f.sent.keys("a").isEmpty())
        f.canPost = true
        f.notifier.onQuota(saved(state(20.0)))
        assertEquals(1, f.shown.size)
    }

    @Test fun newPeriodAlertsAgain() = runTest {
        val f = Fixture()
        f.notifier.onQuota(saved(state(150.0)))
        f.notifier.onQuota(saved(state(150.0, end = LocalDate.of(2027, 1, 31))))
        assertEquals(2, f.shown.size)
    }

    @Test fun eachProfileGetsItsOwnAlertAndSwitchingBackDoesNotRepeat() = runTest {
        val f = Fixture()
        val q = state(150.0) // same period end for both profiles
        f.notifier.onQuota(saved(q, "a"))
        f.notifier.onQuota(saved(q, "b"))
        assertEquals(2, f.shown.size)
        f.notifier.onQuota(saved(q, "a"))
        f.notifier.onQuota(saved(q, "b"))
        assertEquals(2, f.shown.size)
        assertEquals(setOf("GENERAL_LOW:5:TOTAL:2026-12-31"), f.sent.keys("a"))
        assertEquals(setOf("GENERAL_LOW:5:TOTAL:2026-12-31"), f.sent.keys("b"))
    }

    @Test fun sentKeysKeepOnlyTheNewestTwenty() = runTest {
        val sent = SentAlerts(MemoryDataStore())
        sent.add("a", (1..15).map { "k$it" })
        sent.add("a", (16..25).map { "k$it" })
        val keys = sent.keys("a")
        assertEquals(20, keys.size)
        assertEquals((6..25).map { "k$it" }.toSet(), keys)
    }

    @Test fun stateCacheEmitsFreshSavesOnly() = runTest(UnconfinedTestDispatcher()) {
        val cache = StateCache(MemoryDataStore())
        cache.save(state(150.0), 1L) // before anyone listens: a cached value is not announced later
        val seen = mutableListOf<SavedQuota>()
        val job = launch { cache.saved.toList(seen) }
        cache.save(state(100.0), 2L, "p1")
        job.cancel()
        assertEquals(1, seen.size)
        assertEquals(100.0, seen.single().state.quotas.first().remainingMb, 0.0)
        assertEquals("p1", seen.single().profileId)
    }
}
