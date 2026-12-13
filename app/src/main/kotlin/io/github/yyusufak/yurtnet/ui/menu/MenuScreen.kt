package io.github.yyusufak.yurtnet.ui.menu

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.Cities
import io.github.yyusufak.yurtnet.core.Meal
import io.github.yyusufak.yurtnet.ui.currentLocale
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

@Composable
private fun dayTitle(locale: Locale): DateTimeFormatter = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale) }

@Composable
private fun monthTitle(locale: Locale): DateTimeFormatter = remember(locale) { DateTimeFormatter.ofPattern("LLLL yyyy", locale) }

/** Horizontal drag needed to change the day by swiping. */
private val SwipeDistance = 72.dp

@Composable
fun MenuScreen(
    state: MenuUiState,
    onBack: () -> Unit,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    onToday: () -> Unit,
    onOpenMonthView: () -> Unit,
    onCloseMonthView: () -> Unit,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onPickDay: (LocalDate) -> Unit,
    onChooseCity: (String) -> Unit,
    onChangeCity: () -> Unit,
    onCancelChangeCity: () -> Unit,
    onDismissMessage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Back steps out of the picker (when it was opened over a chosen city) and of the calendar first.
    BackHandler(enabled = state.changingCity || (state.monthView && !state.showPicker)) {
        if (state.changingCity) onCancelChangeCity() else onCloseMonthView()
    }
    Column(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.nav_back)) }
            Text(
                stringResource(R.string.menu_title),
                Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            if (state.city != null && !state.showPicker) {
                val description = stringResource(
                    if (state.monthView) R.string.menu_day_view_description else R.string.menu_month_view_description,
                )
                TextButton(
                    onClick = if (state.monthView) onCloseMonthView else onOpenMonthView,
                    modifier = Modifier.semantics { contentDescription = description },
                ) {
                    Text(stringResource(if (state.monthView) R.string.menu_day_view else R.string.menu_month_view))
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                !state.cityLoaded -> Unit // the saved province is being read
                state.showPicker -> CityPicker(
                    onChoose = onChooseCity,
                    onCancel = if (state.changingCity) onCancelChangeCity else null,
                    message = state.message,
                    onDismissMessage = onDismissMessage,
                )
                state.monthView -> MonthView(state, onPreviousMonth, onNextMonth, onPickDay, onChangeCity)
                else -> DayView(state, onPreviousDay, onNextDay, onToday, onChangeCity)
            }
        }
        Text(
            stringResource(R.string.menu_disclaimer),
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .padding(horizontal = 16.dp, vertical = 8.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun DayView(
    state: MenuUiState,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    onToday: () -> Unit,
    onChangeCity: () -> Unit,
) {
    val locale = currentLocale()
    val previous by rememberUpdatedState(onPreviousDay)
    val next by rememberUpdatedState(onNextDay)
    val threshold = with(LocalDensity.current) { SwipeDistance.toPx() }
    Column(
        Modifier
            .fillMaxSize()
            // Swiping left shows the next day, right the previous one. The arrows do the same for those who
            // cannot or do not want to swipe; vertical scrolling is untouched (only horizontal drags are claimed).
            .pointerInput(threshold) {
                var travelled = 0f
                detectHorizontalDragGestures(
                    onDragStart = { travelled = 0f },
                    onDragCancel = { travelled = 0f },
                    onDragEnd = {
                        if (travelled <= -threshold) next() else if (travelled >= threshold) previous()
                        travelled = 0f
                    },
                    onHorizontalDrag = { _, dragAmount -> travelled += dragAmount },
                )
            }
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CityLine(state.city?.name.orEmpty(), onChangeCity)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ArrowButton(false, stringResource(R.string.menu_prev_day), onPreviousDay)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    dayTitle(locale).format(state.selected),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    state.selected.dayOfWeek.getDisplayName(TextStyle.FULL, locale),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            ArrowButton(true, stringResource(R.string.menu_next_day), onNextDay)
        }
        OutlinedButton(
            onClick = onToday,
            enabled = !state.isToday,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) { Text(stringResource(R.string.menu_today)) }

        val day = state.day
        when {
            state.monthEmpty -> EmptyMonth(state.city?.name.orEmpty())
            day != null -> {
                MealCard(R.string.menu_breakfast, day.breakfast)
                MealCard(R.string.menu_dinner, day.dinner)
            }
            state.months.containsKey(YearMonth.from(state.selected)) -> {
                Text(
                    stringResource(R.string.menu_day_none),
                    Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
}

@Composable
private fun CityLine(cityName: String, onChangeCity: () -> Unit) {
    val description = stringResource(R.string.menu_city_change, cityName)
    TextButton(
        onClick = onChangeCity,
        modifier = Modifier.semantics { contentDescription = description },
    ) {
        Text(cityName, Modifier.clearAndSetSemantics { })
        Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
    }
}

@Composable
private fun ArrowButton(forward: Boolean, description: String, onClick: () -> Unit) {
    // The icon carries no description of its own; the button says what it does.
    IconButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = description }) {
        Icon(
            if (forward) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            contentDescription = null,
            modifier = Modifier.size(32.dp),
        )
    }
}

@Composable
private fun EmptyMonth(cityName: String) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.menu_empty, cityName), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.menu_contribute), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun MealCard(@StringRes title: Int, meal: Meal?) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(title),
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (meal?.kcal != null) {
                    val description = stringResource(R.string.menu_kcal_description, meal.kcal!!)
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.semantics { contentDescription = description },
                    ) {
                        Text(
                            stringResource(R.string.menu_kcal, meal.kcal!!),
                            Modifier.padding(horizontal = 10.dp, vertical = 2.dp).clearAndSetSemantics { },
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
            if (meal == null) {
                Text(stringResource(R.string.menu_meal_none), style = MaterialTheme.typography.bodyMedium)
            } else {
                meal.labels().forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
            }
        }
    }
}

@Composable
private fun MonthView(
    state: MenuUiState,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onPickDay: (LocalDate) -> Unit,
    onChangeCity: () -> Unit,
) {
    val locale = currentLocale()
    val dayFormat = dayTitle(locale) // one formatter for all the cells
    val month = state.calendarMonth
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CityLine(state.city?.name.orEmpty(), onChangeCity)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ArrowButton(false, stringResource(R.string.menu_prev_month), onPreviousMonth)
            Text(
                monthTitle(locale).format(month).replaceFirstChar { it.titlecase(locale) },
                Modifier.weight(1f),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            ArrowButton(true, stringResource(R.string.menu_next_month), onNextMonth)
        }
        Row(Modifier.fillMaxWidth()) {
            DayOfWeek.entries.forEach { dow ->
                Text(
                    dow.getDisplayName(TextStyle.SHORT, locale),
                    Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        val leading = month.atDay(1).dayOfWeek.value - 1 // Monday first
        val cells: List<LocalDate?> = List(leading) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { date -> DayCell(date, state, dayFormat, onPickDay, Modifier.weight(1f)) }
                repeat(7 - week.size) { Box(Modifier.weight(1f)) }
            }
        }
        if (state.isEmpty(month)) EmptyMonth(state.city?.name.orEmpty())
    }
}

@Composable
private fun DayCell(date: LocalDate?, state: MenuUiState, dayFormat: DateTimeFormatter, onPick: (LocalDate) -> Unit, modifier: Modifier) {
    if (date == null) {
        Box(modifier.heightIn(min = 52.dp))
        return
    }
    val hasMenu = state.hasMenu(date)
    val selected = date == state.selected
    val label = stringResource(
        if (hasMenu) R.string.menu_cell_with_menu else R.string.menu_cell_without_menu,
        dayFormat.format(date),
    )
    val primary = MaterialTheme.colorScheme.primaryContainer
    Box(
        modifier
            // 52 dp minus the 2 dp frame leaves a 48 dp touch height; the width is a seventh of the screen.
            .heightIn(min = 52.dp)
            .padding(2.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) primary else MaterialTheme.colorScheme.surface)
            .let { if (date == state.today) it.border(1.5.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(10.dp)) else it }
            .clickable(role = Role.Button) { onPick(date) }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clearAndSetSemantics { }) {
            Text(
                date.dayOfMonth.toString(),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (date == state.today) FontWeight.Bold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            )
            Box(
                Modifier
                    .padding(top = 2.dp)
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            !hasMenu -> Color.Transparent
                            selected -> MaterialTheme.colorScheme.onPrimaryContainer
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                    ),
            )
        }
    }
}

@Composable
private fun CityPicker(
    onChoose: (String) -> Unit,
    onCancel: (() -> Unit)?,
    @StringRes message: Int?,
    onDismissMessage: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val matches = remember(query) { Cities.search(query) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.menu_city_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.menu_city_hint), style = MaterialTheme.typography.bodyMedium)
        if (message != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, YurtNetTheme.colors.warn),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(message), Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium) }
        }
        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                if (message != null) onDismissMessage() // typing is the user moving on from the error
            },
            label = { Text(stringResource(R.string.menu_city_search)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (onCancel != null) TextButton(onClick = onCancel) { Text(stringResource(R.string.menu_city_cancel)) }
        if (matches.isEmpty()) {
            Text(stringResource(R.string.menu_city_none), Modifier.fillMaxWidth().padding(16.dp), textAlign = TextAlign.Center)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(matches, key = { it.key }) { city ->
                Text(
                    city.name,
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button) { onChoose(city.key) }
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
}
