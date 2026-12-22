package io.github.yyusufak.yurtnet.core

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuotaAlertsTest {
    private val end = LocalDate.of(2026, 12, 31)

    private fun pkg(
        type: PackageType,
        total: Double,
        remaining: Double,
        end: LocalDate = this.end,
    ) = QuotaPackage(type, total, remaining, LocalDate.of(2026, 12, 1), end, 100_000)

    private fun general(remainingGb: Double, end: LocalDate = this.end) =
        pkg(PackageType.TOTAL, 30 * 1024.0, remainingGb * 1024, end)

    private val social = pkg(PackageType.SOCIAL_MEDIA, 500.0, 0.0)

    @Test fun generalAtOrBelowThreshold() {
        val due = QuotaAlerts.due(listOf(general(5.0)), emptySet(), 5)
        assertEquals(listOf(QuotaAlert(AlertKind.GENERAL_LOW, "GENERAL_LOW:5:TOTAL:2026-12-31", 5 * 1024.0)), due)
        assertTrue(QuotaAlerts.due(listOf(general(5.1)), emptySet(), 5).isEmpty())
    }

    @Test fun thresholdIsTheChosenOne() {
        assertTrue(QuotaAlerts.due(listOf(general(3.0)), emptySet(), 2).isEmpty())
        assertEquals(1, QuotaAlerts.due(listOf(general(8.0)), emptySet(), 10).size)
    }

    @Test fun notRepeatedUntilThresholdOrPeriodChanges() {
        val sent = setOf("GENERAL_LOW:5:TOTAL:2026-12-31")
        assertTrue(QuotaAlerts.due(listOf(general(1.5)), sent, 5).isEmpty())
        assertEquals(1, QuotaAlerts.due(listOf(general(1.5)), sent, 2).size)
        assertEquals(1, QuotaAlerts.due(listOf(general(1.5, LocalDate.of(2027, 1, 31))), sent, 5).size)
    }

    @Test fun socialEmpty() {
        val due = QuotaAlerts.due(listOf(social), emptySet())
        assertEquals(listOf(QuotaAlert(AlertKind.SOCIAL_EMPTY, "SOCIAL_EMPTY:SOCIAL_MEDIA:2026-12-31")), due)
        assertTrue(QuotaAlerts.due(listOf(social), setOf(due.single().key)).isEmpty())
        assertTrue(QuotaAlerts.due(listOf(pkg(PackageType.SOCIAL_MEDIA, 500.0, 10.0)), emptySet()).isEmpty())
    }

    @Test fun brokenNumbersNeverAlert() {
        val quotas = listOf(pkg(PackageType.TOTAL, 0.0, 0.0), pkg(PackageType.SOCIAL_MEDIA, 500.0, 600.0))
        assertTrue(QuotaAlerts.due(quotas, emptySet()).isEmpty())
    }

    @Test fun overdrawnGeneralShowsZeroLeft() {
        val due = QuotaAlerts.due(listOf(general(-0.1)), emptySet())
        assertEquals(0.0, due.single().remainingMb, 0.0)
    }
}
