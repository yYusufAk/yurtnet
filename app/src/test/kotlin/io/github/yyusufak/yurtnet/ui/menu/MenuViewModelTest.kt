package io.github.yyusufak.yurtnet.ui.menu

import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.MenuParser
import io.github.yyusufak.yurtnet.core.MonthMenu
import java.io.IOException
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MenuViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private var today = LocalDate.of(2026, 12, 13)
    private val city = MutableStateFlow<String?>(null)
    private val saved = mutableListOf<String>()
    private val data = HashMap<Pair<String, YearMonth>, MonthMenu>()
    private val fresh = HashMap<Pair<String, YearMonth>, MonthMenu>() // what a refresh will bring
    private val loads = mutableListOf<Pair<String, YearMonth>>()
    private val refreshes = mutableListOf<Pair<String, YearMonth>>()
    private var saveFails = false
    private var refreshFails = false
    private var loadFails = false

    private fun month(city: String, ym: YearMonth, vararg days: Int, dinner: String = "Çorba"): MonthMenu {
        val body = days.joinToString(",") { """"$ym-${"%02d".format(it)}":{"dinner":["$dinner"]}""" }
        return MenuParser.parse("""{"city":"$city","month":"$ym","days":{$body}}""")!!
    }

    private fun vm() = MenuViewModel(
        city = city,
        saveCity = { if (saveFails) throw IOException("disk"); saved += it; city.value = it },
        local = { c, ym ->
            loads += c to ym
            if (loadFails) throw IOException("disk")
            data[c to ym]
        },
        refresh = { c, ym ->
            refreshes += c to ym
            if (refreshFails) throw IOException("net")
            fresh[c to ym]?.let { data[c to ym] = it; true } ?: false
        },
        clock = { today },
    )

    private val dec = YearMonth.of(2026, 12)

    @Test fun firstOpenAsksForTheCity() = runTest {
        val v = vm()
        assertFalse(v.ui.value.showPicker) // not before the setting was read
        advanceUntilIdle()
        assertTrue(v.ui.value.showPicker)
        assertNull(v.ui.value.city)
        assertTrue(loads.isEmpty())
    }

    @Test fun choosingACitySavesItAndLoadsTodaysMonth() = runTest {
        data["ankara" to dec] = month("ankara", dec, 13, 14)
        val v = vm()
        advanceUntilIdle()
        v.chooseCity("ankara")
        advanceUntilIdle()
        assertEquals(listOf("ankara"), saved)
        val s = v.ui.value
        assertFalse(s.showPicker)
        assertEquals("Ankara", s.city!!.name)
        assertEquals(today, s.selected)
        assertNotNull(s.day)
        assertEquals(listOf("ankara" to dec), loads)
        assertEquals(listOf("ankara" to dec), refreshes)
    }

    @Test fun savedCityOpensDirectly() = runTest {
        city.value = "izmir"
        data["izmir" to dec] = month("izmir", dec, 13)
        val v = vm()
        advanceUntilIdle()
        assertFalse(v.ui.value.showPicker)
        assertEquals("İzmir", v.ui.value.city!!.name)
        assertNotNull(v.ui.value.day)
    }

    @Test fun savingTheCityFailingShowsAMessage() = runTest {
        saveFails = true
        val v = vm()
        advanceUntilIdle()
        v.chooseCity("ankara")
        advanceUntilIdle()
        assertEquals(R.string.msg_menu_city_failed, v.ui.value.message)
        assertTrue(v.ui.value.showPicker)
        v.dismissMessage()
        assertNull(v.ui.value.message)
    }

    @Test fun aSuccessfulSaveClearsTheOldError() = runTest {
        saveFails = true
        val v = vm()
        advanceUntilIdle()
        v.chooseCity("ankara")
        advanceUntilIdle()
        assertEquals(R.string.msg_menu_city_failed, v.ui.value.message)
        saveFails = false
        v.chooseCity("ankara")
        advanceUntilIdle()
        assertNull(v.ui.value.message)
    }

    @Test fun aFailedRefreshIsRetriedWhenTheScreenIsOpenedAgain() = runTest {
        city.value = "ankara"
        data["ankara" to dec] = month("ankara", dec, 13)
        refreshFails = true // e.g. on GSBWIFI before the login
        val v = vm()
        advanceUntilIdle()
        assertEquals(1, refreshes.size)
        refreshFails = false
        fresh["ankara" to dec] = month("ankara", dec, 13, dinner = "New")
        v.onOpen()
        advanceUntilIdle()
        assertEquals(2, refreshes.size)
        assertEquals("New", v.ui.value.day!!.dinner!!.items[0][0])
    }

    @Test fun unknownCityKeyIsIgnored() = runTest {
        val v = vm()
        advanceUntilIdle()
        v.chooseCity("atlantis")
        advanceUntilIdle()
        assertTrue(saved.isEmpty())
    }

    @Test fun arrowsMoveByDayAndLoadTheOtherMonthsFile() = runTest {
        city.value = "ankara"
        data["ankara" to dec] = month("ankara", dec, 31)
        data["ankara" to YearMonth.of(2027, 1)] = month("ankara", YearMonth.of(2027, 1), 1)
        val v = vm()
        advanceUntilIdle()
        today = LocalDate.of(2026, 12, 13)
        v.selectDate(LocalDate.of(2026, 12, 31))
        advanceUntilIdle()
        assertNotNull(v.ui.value.day)
        v.nextDay()
        // Before the January file arrived there is no empty-month notice to flash.
        assertFalse(v.ui.value.monthEmpty)
        advanceUntilIdle()
        assertEquals(LocalDate.of(2027, 1, 1), v.ui.value.selected)
        assertNotNull(v.ui.value.day)
        assertTrue(("ankara" to YearMonth.of(2027, 1)) in loads)
        v.previousDay()
        v.previousDay()
        advanceUntilIdle()
        assertEquals(LocalDate.of(2026, 12, 30), v.ui.value.selected)
        assertNull(v.ui.value.day)
        assertFalse(v.ui.value.monthEmpty) // the month has data, just not for this day
    }

    @Test fun monthLoadsOnlyOnce() = runTest {
        city.value = "ankara"
        data["ankara" to dec] = month("ankara", dec, 1, 2, 3)
        val v = vm()
        advanceUntilIdle()
        v.nextDay(); v.nextDay(); v.previousDay()
        advanceUntilIdle()
        assertEquals(1, loads.size)
        assertEquals(1, refreshes.size)
    }

    @Test fun todayButtonComesBack() = runTest {
        city.value = "ankara"
        val v = vm()
        advanceUntilIdle()
        v.selectDate(LocalDate.of(2026, 3, 2))
        advanceUntilIdle()
        assertEquals(LocalDate.of(2026, 3, 2), v.ui.value.selected)
        assertFalse(v.ui.value.isToday)
        v.goToday()
        assertEquals(today, v.ui.value.selected)
        assertTrue(v.ui.value.isToday)
    }

    @Test fun missingMonthShowsTheEmptyNotice() = runTest {
        city.value = "ankara"
        val v = vm()
        assertFalse(v.ui.value.monthEmpty)
        advanceUntilIdle()
        assertTrue(v.ui.value.monthEmpty)
        assertNull(v.ui.value.day)
    }

    @Test fun downloadedFileReplacesWhatWasShown() = runTest {
        city.value = "ankara"
        data["ankara" to dec] = month("ankara", dec, 13, dinner = "Old")
        fresh["ankara" to dec] = month("ankara", dec, 13, dinner = "New")
        val v = vm()
        advanceUntilIdle()
        assertEquals("New", v.ui.value.day!!.dinner!!.items[0][0])
        assertEquals(2, loads.size) // cached first, then again after the download
    }

    @Test fun offlineRefreshKeepsTheLocalData() = runTest {
        city.value = "ankara"
        data["ankara" to dec] = month("ankara", dec, 13)
        refreshFails = true
        val v = vm()
        advanceUntilIdle()
        assertNotNull(v.ui.value.day)
        assertNull(v.ui.value.message)
    }

    @Test fun unreadableLocalDataIsJustEmpty() = runTest {
        city.value = "ankara"
        loadFails = true
        val v = vm()
        advanceUntilIdle()
        assertTrue(v.ui.value.monthEmpty)
        assertNull(v.ui.value.message)
    }

    @Test fun cachedDataShowsBeforeTheDownloadFinishes() = runTest {
        city.value = "ankara"
        data["ankara" to dec] = month("ankara", dec, 13)
        val gate = CompletableDeferred<Unit>()
        val v = MenuViewModel(
            city = city,
            saveCity = {},
            local = { c, ym -> data[c to ym] },
            refresh = { _, _ -> gate.await(); false },
            clock = { today },
        )
        advanceUntilIdle()
        assertNotNull(v.ui.value.day) // refresh still pending
        gate.complete(Unit)
        advanceUntilIdle()
        assertNotNull(v.ui.value.day)
    }

    @Test fun monthViewPicksADay() = runTest {
        city.value = "ankara"
        data["ankara" to dec] = month("ankara", dec, 5, 13)
        val v = vm()
        advanceUntilIdle()
        v.openMonthView()
        assertTrue(v.ui.value.monthView)
        assertEquals(dec, v.ui.value.calendarMonth)
        assertTrue(v.ui.value.hasMenu(LocalDate.of(2026, 12, 5)))
        assertFalse(v.ui.value.hasMenu(LocalDate.of(2026, 12, 6)))
        v.pickDay(LocalDate.of(2026, 12, 5))
        assertFalse(v.ui.value.monthView)
        assertEquals(LocalDate.of(2026, 12, 5), v.ui.value.selected)
    }

    @Test fun monthViewNavigatesMonthsAndLoadsThem() = runTest {
        city.value = "ankara"
        val jan = YearMonth.of(2027, 1)
        data["ankara" to jan] = month("ankara", jan, 4)
        val v = vm()
        advanceUntilIdle()
        v.openMonthView()
        v.nextMonth()
        advanceUntilIdle()
        assertEquals(jan, v.ui.value.calendarMonth)
        assertTrue(v.ui.value.hasMenu(LocalDate.of(2027, 1, 4)))
        // Browsing the calendar does not move the selected day.
        assertEquals(today, v.ui.value.selected)
        v.previousMonth(); v.previousMonth()
        assertEquals(YearMonth.of(2026, 11), v.ui.value.calendarMonth)
    }

    @Test fun changingTheCityReloadsEverything() = runTest {
        city.value = "ankara"
        data["ankara" to dec] = month("ankara", dec, 13, dinner = "A")
        data["izmir" to dec] = month("izmir", dec, 13, dinner = "I")
        val v = vm()
        advanceUntilIdle()
        v.changeCity()
        assertTrue(v.ui.value.showPicker)
        v.cancelChangeCity()
        assertFalse(v.ui.value.showPicker)
        v.changeCity()
        v.chooseCity("izmir")
        advanceUntilIdle()
        assertFalse(v.ui.value.showPicker)
        assertEquals("I", v.ui.value.day!!.dinner!!.items[0][0])
    }

    @Test fun reopeningOnANewDayFollowsToday() = runTest {
        city.value = "ankara"
        val v = vm()
        advanceUntilIdle()
        today = LocalDate.of(2026, 12, 14)
        v.onOpen()
        assertEquals(LocalDate.of(2026, 12, 14), v.ui.value.selected)
        assertEquals(LocalDate.of(2026, 12, 14), v.ui.value.today)
        // Someone who moved to another day stays there.
        v.selectDate(LocalDate.of(2026, 12, 20))
        today = LocalDate.of(2026, 12, 15)
        v.onOpen()
        assertEquals(LocalDate.of(2026, 12, 20), v.ui.value.selected)
        assertEquals(LocalDate.of(2026, 12, 15), v.ui.value.today)
    }
}
