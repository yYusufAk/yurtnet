package io.github.yyusufak.yurtnet.data

import java.time.YearMonth
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

class MenuSettingsTest {
    private val dec = YearMonth.of(2026, 12)

    @Test fun cityStartsUnsetAndPersists() = runTest {
        val store = MemoryDataStore()
        val settings = MenuSettings(store)
        assertNull(settings.city.first())
        settings.setCity("sanliurfa")
        assertEquals("sanliurfa", MenuSettings(store).city.first())
    }

    @Test fun unknownCityIsRefused() = runTest {
        val settings = MenuSettings(MemoryDataStore())
        try {
            settings.setCity("atlantis")
            fail()
        } catch (e: IllegalArgumentException) {
            assertNull(settings.city.first())
        }
    }

    @Test fun fetchMemoryIsPerCityAndMonth() = runTest {
        val settings = MenuSettings(MemoryDataStore())
        assertNull(settings.lastFetch("ankara", dec))
        settings.recordFetch("ankara", dec, "2026-12-13T09", "\"v1\"")
        assertEquals("2026-12-13T09", settings.lastFetch("ankara", dec))
        assertEquals("\"v1\"", settings.etag("ankara", dec))
        assertNull(settings.lastFetch("izmir", dec))
        assertNull(settings.lastFetch("ankara", YearMonth.of(2027, 1)))
        settings.recordFetch("ankara", dec, "2026-12-14T00", null)
        assertNull(settings.etag("ankara", dec))
    }

    @Test fun liveVisitsArePerCity() = runTest {
        val settings = MenuSettings(MemoryDataStore())
        assertNull(settings.lastLive("samsun"))
        settings.recordLive("samsun", "2026-12-20T12")
        assertEquals("2026-12-20T12", settings.lastLive("samsun"))
        assertNull(settings.lastLive("ankara"))
    }
}
