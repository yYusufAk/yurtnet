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

    private fun general(remainingPercent: Double, end: LocalDate = this.end) =
        pkg(PackageType.TOTAL, 1000.0, 1000.0 * remainingPercent / 100, end)

    @Test fun general80() {
        val due = QuotaAlerts.due(listOf(general(19.0)), emptySet())
        assertEquals(listOf(QuotaAlert(AlertKind.GENERAL_80, "GENERAL_80:TOTAL:2026-12-31")), due)
    }

    @Test fun general95BothDue() {
        val due = QuotaAlerts.due(listOf(general(4.0)), emptySet())
        assertEquals(listOf(AlertKind.GENERAL_95), due.map { it.kind })
    }

    @Test fun socialEmpty() {
        val due = QuotaAlerts.due(listOf(pkg(PackageType.SOCIAL_MEDIA, 500.0, 0.0)), emptySet())
        assertEquals(listOf(QuotaAlert(AlertKind.SOCIAL_EMPTY, "SOCIAL_EMPTY:SOCIAL_MEDIA:2026-12-31")), due)
    }

    @Test fun notRepeated() {
        val sent = setOf("GENERAL_80:TOTAL:2026-12-31")
        assertTrue(QuotaAlerts.due(listOf(general(19.0)), sent).isEmpty())
        val social = pkg(PackageType.SOCIAL_MEDIA, 500.0, 0.0)
        assertTrue(QuotaAlerts.due(listOf(social), setOf("SOCIAL_EMPTY:SOCIAL_MEDIA:2026-12-31")).isEmpty())
    }

    @Test fun newPeriodResets() {
        val sent = setOf("GENERAL_80:TOTAL:2026-12-31")
        val next = LocalDate.of(2027, 1, 31)
        val due = QuotaAlerts.due(listOf(general(19.0, next)), sent)
        assertEquals(listOf("GENERAL_80:TOTAL:2027-01-31"), due.map { it.key })
    }

    @Test fun ninetyFiveSentDoesNotBringBackEighty() {
        val sent = setOf("GENERAL_95:TOTAL:2026-12-31")
        assertTrue(QuotaAlerts.due(listOf(general(4.0)), sent).isEmpty())
        assertTrue(QuotaAlerts.due(listOf(general(10.0)), sent).isEmpty())
    }

    @Test fun eightySentThenNinetyFiveFires() {
        val sent = setOf("GENERAL_80:TOTAL:2026-12-31")
        assertEquals(listOf(AlertKind.GENERAL_95), QuotaAlerts.due(listOf(general(3.0)), sent).map { it.kind })
    }

    @Test fun belowThresholdsIsQuiet() {
        assertTrue(QuotaAlerts.due(listOf(general(21.0)), emptySet()).isEmpty())
        assertTrue(QuotaAlerts.due(listOf(pkg(PackageType.SOCIAL_MEDIA, 500.0, 10.0)), emptySet()).isEmpty())
    }

    @Test fun exactThresholds() {
        assertEquals(listOf(AlertKind.GENERAL_80), QuotaAlerts.due(listOf(general(20.0)), emptySet()).map { it.kind })
        assertEquals(listOf(AlertKind.GENERAL_95), QuotaAlerts.due(listOf(general(5.0)), emptySet()).map { it.kind })
    }

    @Test fun floatingPointNoiseDoesNotHideExactThreshold() {
        val total = 24280.82
        val q = pkg(PackageType.TOTAL, total, total - total * 0.8)
        assertEquals(listOf(AlertKind.GENERAL_80), QuotaAlerts.due(listOf(q), emptySet()).map { it.kind })
    }

    @Test fun zeroTotalNeverAlerts() {
        val quotas = listOf(
            pkg(PackageType.TOTAL, 0.0, 0.0),
            pkg(PackageType.SOCIAL_MEDIA, 0.0, 0.0),
        )
        assertTrue(QuotaAlerts.due(quotas, emptySet()).isEmpty())
    }

    @Test fun remainingAboveTotalNeverAlerts() {
        val quotas = listOf(
            pkg(PackageType.TOTAL, 1000.0, 1500.0),
            pkg(PackageType.SOCIAL_MEDIA, 500.0, 600.0),
        )
        assertTrue(QuotaAlerts.due(quotas, emptySet()).isEmpty())
    }

    @Test fun overdrawnGeneralCountsAsNinetyFive() {
        val due = QuotaAlerts.due(listOf(pkg(PackageType.TOTAL, 1000.0, -20.0)), emptySet())
        assertEquals(listOf(AlertKind.GENERAL_95), due.map { it.kind })
    }

    @Test fun generalAndSocialTogether() {
        val due = QuotaAlerts.due(
            listOf(general(10.0), pkg(PackageType.SOCIAL_MEDIA, 500.0, 0.0)),
            emptySet(),
        )
        assertEquals(listOf(AlertKind.GENERAL_80, AlertKind.SOCIAL_EMPTY), due.map { it.kind })
    }
}
