package io.github.yyusufak.yurtnet.ui.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutostartGuideTest {
    @Test fun xiaomiFamilyMatchesByManufacturerOrBrandIgnoringCase() {
        assertTrue(AutostartGuide.appliesTo("Xiaomi", "Redmi"))
        assertTrue(AutostartGuide.appliesTo("XIAOMI", "xiaomi"))
        assertTrue(AutostartGuide.appliesTo("unknown", "POCO")) // brand alone is enough
        assertTrue(AutostartGuide.appliesTo("Redmi", null))
        assertTrue(AutostartGuide.appliesTo(" poco ", ""))
    }

    @Test fun otherMakersDoNotShowTheCard() {
        assertFalse(AutostartGuide.appliesTo("samsung", "samsung"))
        assertFalse(AutostartGuide.appliesTo("Google", "google"))
        assertFalse(AutostartGuide.appliesTo(null, null))
        assertFalse(AutostartGuide.appliesTo("", ""))
        assertFalse(AutostartGuide.appliesTo("xiaomiish-not", "x")) // whole names only
    }
}
