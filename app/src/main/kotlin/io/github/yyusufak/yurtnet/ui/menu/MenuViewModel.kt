package io.github.yyusufak.yurtnet.ui.menu

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.Cities
import io.github.yyusufak.yurtnet.core.City
import io.github.yyusufak.yurtnet.core.DayMenu
import io.github.yyusufak.yurtnet.core.MonthMenu
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MenuUiState(
    /** The saved province was read (even if there is none), so the picker is not flashed before that. */
    val cityLoaded: Boolean = false,
    val city: City? = null,
    /** The user asked to pick another province while one is set. */
    val changingCity: Boolean = false,
    val today: LocalDate,
    val selected: LocalDate,
    val monthView: Boolean = false,
    /** The month the calendar grid shows. */
    val calendarMonth: YearMonth,
    /** Months read so far; a null value means "looked, nothing there". */
    val months: Map<YearMonth, MonthMenu?> = emptyMap(),
    @StringRes val message: Int? = null,
) {
    val showPicker: Boolean get() = cityLoaded && (city == null || changingCity)
    val isToday: Boolean get() = selected == today

    private val selectedMonth: YearMonth get() = YearMonth.from(selected)
    val monthMenu: MonthMenu? get() = months[selectedMonth]
    val day: DayMenu? get() = monthMenu?.days?.get(selected)

    /** The selected month was read and holds no menu at all: the "not added yet" notice. Never before it was read. */
    val monthEmpty: Boolean get() = isEmpty(selectedMonth)

    /** [month] was read and holds no menu at all. */
    fun isEmpty(month: YearMonth): Boolean = months.containsKey(month) && months[month]?.days.isNullOrEmpty()

    fun hasMenu(date: LocalDate): Boolean = months[YearMonth.from(date)]?.days?.containsKey(date) == true
}

/**
 * The meal menu screen. [local] reads what is on the phone (files only, quick), [refresh] tops it up from the
 * network (at most once per three hours, see MenuRepository) and says whether something new was stored; the screen shows
 * the local data at once and swaps in the new file when it arrives. Network trouble is silent.
 * The selected province is [city] (saved through [saveCity]); until there is one the screen asks for it.
 * Each month is read once per province; moving to another month (arrows, calendar) reads that month's file.
 */
class MenuViewModel(
    city: Flow<String?>,
    private val saveCity: suspend (String) -> Unit,
    private val local: suspend (city: String, month: YearMonth) -> MonthMenu?,
    private val refresh: suspend (city: String, month: YearMonth) -> Boolean,
    private val clock: () -> LocalDate = { LocalDate.now(ZoneId.systemDefault()) },
) : ViewModel() {

    private val _ui = MutableStateFlow(clock().let { MenuUiState(today = it, selected = it, calendarMonth = YearMonth.from(it)) })
    val ui: StateFlow<MenuUiState> = _ui.asStateFlow()

    /** Months already asked for under the current [generation] (a province change starts a new one). */
    private val requested = HashSet<YearMonth>()
    private var generation = 0

    init {
        viewModelScope.launch {
            city.collect { key ->
                val c = key?.let(Cities::byKey)
                val before = _ui.value
                if (before.cityLoaded && before.city?.key == c?.key) return@collect
                generation++
                requested.clear()
                _ui.update { it.copy(cityLoaded = true, city = c, changingCity = false, months = emptyMap()) }
                if (c != null) {
                    request(YearMonth.from(_ui.value.selected))
                    if (_ui.value.monthView) request(_ui.value.calendarMonth)
                }
            }
        }
    }

    /** The screen was opened (again): "today" may have moved on; someone who was looking at today follows it. */
    fun onOpen() {
        val now = clock()
        // Asked for again on every opening: a refresh that failed (offline, GSBWIFI not logged in yet) is retried,
        // one that succeeded is throttled by the repository (once per three hours).
        requested.clear()
        _ui.update {
            if (it.today == now) it else it.copy(today = now, selected = if (it.selected == it.today) now else it.selected)
        }
        request(YearMonth.from(_ui.value.selected))
        if (_ui.value.monthView) request(_ui.value.calendarMonth)
    }

    fun chooseCity(key: String) {
        if (Cities.byKey(key) == null) return
        viewModelScope.launch {
            try {
                saveCity(key)
                _ui.update { it.copy(changingCity = false, message = null) } // also when it is the same province: no new emission then
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(message = R.string.msg_menu_city_failed) }
            }
        }
    }

    fun changeCity() = _ui.update { it.copy(changingCity = true) }

    fun cancelChangeCity() = _ui.update { it.copy(changingCity = false) }

    fun dismissMessage() = _ui.update { it.copy(message = null) }

    fun selectDate(date: LocalDate) {
        _ui.update { it.copy(selected = date) }
        request(YearMonth.from(date))
    }

    fun nextDay() = selectDate(_ui.value.selected.plusDays(1))

    fun previousDay() = selectDate(_ui.value.selected.minusDays(1))

    fun goToday() {
        val now = clock()
        _ui.update { it.copy(today = now) }
        selectDate(now)
    }

    fun openMonthView() {
        val month = YearMonth.from(_ui.value.selected)
        _ui.update { it.copy(monthView = true, calendarMonth = month) }
        request(month)
    }

    fun closeMonthView() = _ui.update { it.copy(monthView = false) }

    fun nextMonth() = showMonth(_ui.value.calendarMonth.plusMonths(1))

    fun previousMonth() = showMonth(_ui.value.calendarMonth.minusMonths(1))

    private fun showMonth(month: YearMonth) {
        _ui.update { it.copy(calendarMonth = month) }
        request(month)
    }

    /** A day tapped in the calendar: go to it and leave the calendar. */
    fun pickDay(date: LocalDate) {
        _ui.update { it.copy(selected = date, monthView = false) }
        request(YearMonth.from(date))
    }

    /** Reads [month] of the current province once: what is local first, then again if the download brought news. */
    private fun request(month: YearMonth) {
        val city = _ui.value.city ?: return
        if (!requested.add(month)) return
        val gen = generation
        viewModelScope.launch {
            publish(gen, month, load(city.key, month))
            val changed = try {
                refresh(city.key, month)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false // offline or the like: what is on the phone stays
            }
            if (changed) load(city.key, month)?.let { publish(gen, month, it) }
        }
    }

    private suspend fun load(city: String, month: YearMonth): MonthMenu? = try {
        local(city, month)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private fun publish(gen: Int, month: YearMonth, menu: MonthMenu?) {
        if (gen != generation) return // the province changed meanwhile: this belongs to the old one
        _ui.update { it.copy(months = it.months + (month to menu)) }
    }
}
