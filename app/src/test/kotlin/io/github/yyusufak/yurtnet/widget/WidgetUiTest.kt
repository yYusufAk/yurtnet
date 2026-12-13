package io.github.yyusufak.yurtnet.widget

import io.github.yyusufak.yurtnet.core.PackageType
import io.github.yyusufak.yurtnet.core.QuotaPackage
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetUiTest {
    private val labels = WidgetLabels(
        total = "Genel",
        social = "Sosyal",
        justNow = "Az önce",
        ago = { "$it önce" },
        progressDescription = { line, percent -> "$line, yüzde $percent kaldı" },
    )

    private fun pkg(type: PackageType, totalGb: Int, remainingGb: Double) = QuotaPackage(
        type, totalGb * 1024.0, remainingGb * 1024.0, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), 3600,
    )

    private val total = pkg(PackageType.TOTAL, 32, 12.4)
    private val social = pkg(PackageType.SOCIAL_MEDIA, 5, 3.0)

    @Test fun noCacheIsTheEmptyState() {
        assertEquals(WidgetUi.Empty, buildWidgetUi(null, nowMs = 1000, labels = labels))
    }

    @Test fun cachedQuotaGivesOneLinePerPackageTotalFirst() {
        val ui = buildWidgetUi(WidgetCache(listOf(social, total), atMs = 0, locked = false), nowMs = 200_000, labels = labels)
        ui as WidgetUi.Quota
        assertEquals(listOf("Genel 12,4 / 32 GB", "Sosyal 3 / 5 GB"), ui.lines.map { it.text })
        assertEquals(12.4f / 32f, ui.lines[0].fraction, 0.001f)
        assertEquals(0.6f, ui.lines[1].fraction, 0.001f)
        assertEquals("Genel 12,4 / 32 GB, yüzde 38 kaldı", ui.lines[0].description)
        assertEquals("3 dk önce", ui.ago)
        assertFalse(ui.locked)
    }

    @Test fun freshDataSaysJustNow() {
        val ui = buildWidgetUi(WidgetCache(listOf(total), atMs = 1_000, locked = false), nowMs = 30_000, labels = labels) as WidgetUi.Quota
        assertEquals("Az önce", ui.ago)
    }

    @Test fun clockSetBackIsJustNowNotNegative() {
        val ui = buildWidgetUi(WidgetCache(listOf(total), atMs = 50_000, locked = false), nowMs = 1_000, labels = labels) as WidgetUi.Quota
        assertEquals("Az önce", ui.ago)
    }

    @Test fun lockedProfileIsCarriedThrough() {
        val ui = buildWidgetUi(WidgetCache(listOf(total), atMs = 0, locked = true), nowMs = 0, labels = labels) as WidgetUi.Quota
        assertTrue(ui.locked)
    }

    @Test fun cacheWithoutPackagesIsTheEmptyState() {
        assertEquals(WidgetUi.Empty, buildWidgetUi(WidgetCache(emptyList(), atMs = 0, locked = false), nowMs = 0, labels = labels))
    }
}
