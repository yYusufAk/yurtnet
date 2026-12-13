package io.github.yyusufak.yurtnet.core

import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetFormatTest {
    private fun pkg(type: PackageType, totalMb: Double, remainingMb: Double) =
        QuotaPackage(type, totalMb, remainingMb, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), 3600)

    @Test fun lineWithDecimalCommaAndWholeTotal() {
        // 12,4 GB left of 32 GB: the unit is written once, a whole number carries no ",0".
        assertEquals("Genel 12,4 / 32 GB", widgetLine("Genel", pkg(PackageType.TOTAL, 32 * 1024.0, 12.4 * 1024)))
    }

    @Test fun socialPackageUsesItsLabel() {
        assertEquals("Sosyal 3 / 5 GB", widgetLine("Sosyal", pkg(PackageType.SOCIAL_MEDIA, 5 * 1024.0, 3 * 1024.0)))
    }

    @Test fun roundsToOneDecimal() {
        // 12,449 -> 12,4 ; 12,451 -> 12,5 ; 12,96 -> 13 (whole after rounding)
        assertEquals("Genel 12,4 / 32 GB", widgetLine("Genel", pkg(PackageType.TOTAL, 32768.0, 12.449 * 1024)))
        assertEquals("Genel 12,5 / 32 GB", widgetLine("Genel", pkg(PackageType.TOTAL, 32768.0, 12.451 * 1024)))
        assertEquals("Genel 13 / 32 GB", widgetLine("Genel", pkg(PackageType.TOTAL, 32768.0, 12.96 * 1024)))
    }

    @Test fun fractionalTotalKeepsItsDecimal() {
        assertEquals("Genel 0,5 / 1,5 GB", widgetLine("Genel", pkg(PackageType.TOTAL, 1536.0, 512.0)))
    }

    @Test fun smallRemainingStaysInGigabytes() {
        // The two numbers share one unit, so 40 MB left reads "0".
        assertEquals("Genel 0 / 32 GB", widgetLine("Genel", pkg(PackageType.TOTAL, 32768.0, 40.0)))
        assertEquals("Genel 0,4 / 32 GB", widgetLine("Genel", pkg(PackageType.TOTAL, 32768.0, 422.0)))
    }

    @Test fun zeroTotal() {
        assertEquals("Genel 0 / 0 GB", widgetLine("Genel", pkg(PackageType.TOTAL, 0.0, 0.0)))
        assertEquals(0f, quotaFraction(pkg(PackageType.TOTAL, 0.0, 0.0)), 0f)
    }

    @Test fun remainingAboveTotalIsShownAsIsButBarIsFull() {
        val p = pkg(PackageType.TOTAL, 1024.0, 2048.0)
        assertEquals("Genel 2 / 1 GB", widgetLine("Genel", p))
        assertEquals(1f, quotaFraction(p), 0f)
    }

    @Test fun negativeRemainingIsZero() {
        val p = pkg(PackageType.TOTAL, 1024.0, -5.0)
        assertEquals("Genel 0 / 1 GB", widgetLine("Genel", p))
        assertEquals(0f, quotaFraction(p), 0f)
    }

    @Test fun fraction() {
        assertEquals(0.25f, quotaFraction(pkg(PackageType.TOTAL, 4096.0, 1024.0)), 0.0001f)
    }

    @Test fun valueWithoutLabel() {
        assertEquals("12,4 / 32 GB", widgetValue(pkg(PackageType.TOTAL, 32 * 1024.0, 12.4 * 1024)))
    }

    @Test fun englishLocaleUsesADecimalPoint() {
        assertEquals("Total 12.4 / 32 GB", widgetLine("Total", pkg(PackageType.TOTAL, 32 * 1024.0, 12.4 * 1024), Locale.US))
        assertEquals("Total 0.5 / 1.5 GB", widgetLine("Total", pkg(PackageType.TOTAL, 1536.0, 512.0), Locale.ENGLISH))
        assertEquals("12.4 / 32 GB", widgetValue(pkg(PackageType.TOTAL, 32 * 1024.0, 12.4 * 1024), Locale.US))
    }
}
