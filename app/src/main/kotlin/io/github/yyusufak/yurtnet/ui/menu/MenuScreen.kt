package io.github.yyusufak.yurtnet.ui.menu

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.unit.sp
import io.github.yyusufak.yurtnet.core.BREAKFAST_ENDS
import io.github.yyusufak.yurtnet.core.DayMenu
import io.github.yyusufak.yurtnet.core.Favorites
import io.github.yyusufak.yurtnet.ui.components.PillKind
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.Cities
import io.github.yyusufak.yurtnet.core.Meal
import io.github.yyusufak.yurtnet.ui.components.PillButton
import io.github.yyusufak.yurtnet.ui.openUrl
import io.github.yyusufak.yurtnet.ui.YurtIcons
import io.github.yyusufak.yurtnet.ui.components.SegmentedChoice
import io.github.yyusufak.yurtnet.ui.components.SegmentedTextChoice
import io.github.yyusufak.yurtnet.ui.components.YCard
import io.github.yyusufak.yurtnet.ui.currentLocale
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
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

private enum class MealTab { BREAKFAST, DINNER }

/** The issue form students use to send their province's menu (.github/ISSUE_TEMPLATE/menu.yml). */
private const val MENU_CONTRIBUTE_URL = "https://github.com/yYusufAk/yurtnet/issues/new?template=menu.yml"


/**
 * The "Yemek" tab: city, a week strip, Kahvaltı / Akşam. Swiping sideways moves a day, the arrows beside the month a
 * week. (The monthly calendar of the view model is not shown for now: monthly data is not guaranteed.)
 */
@Composable
fun MenuScreen(
    state: MenuUiState,
    onPickDay: (LocalDate) -> Unit,
    onNextDay: () -> Unit,
    onPreviousDay: () -> Unit,
    onToday: () -> Unit,
    onChooseCity: (String) -> Unit,
    onChangeCity: () -> Unit,
    onCancelChangeCity: () -> Unit,
    onDismissMessage: () -> Unit,
    modifier: Modifier = Modifier,
    favorites: Set<String> = emptySet(),
    onToggleFavorite: (String) -> Unit = {},
) {
    // Back steps out of the picker when it was opened over a chosen city.
    BackHandler(enabled = state.changingCity) { onCancelChangeCity() }
    Column(
        modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
    ) {
        when {
            !state.cityLoaded -> Unit // the saved province is being read
            state.showPicker -> CityPicker(
                onChoose = onChooseCity,
                onCancel = if (state.changingCity) onCancelChangeCity else null,
                message = state.message,
                onDismissMessage = onDismissMessage,
            )
            else -> DayView(state, favorites, onToggleFavorite, onPickDay, onPreviousDay, onNextDay, onToday, onChangeCity)
        }
    }
}

@Composable
private fun DayView(
    state: MenuUiState,
    favorites: Set<String>,
    onToggleFavorite: (String) -> Unit,
    onPickDay: (LocalDate) -> Unit,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    onToday: () -> Unit,
    onChangeCity: () -> Unit,
) {
    val colors = YurtNetTheme.colors
    val locale = currentLocale()
    val previous by rememberUpdatedState(onPreviousDay)
    val next by rememberUpdatedState(onNextDay)
    val threshold = with(LocalDensity.current) { SwipeDistance.toPx() }
    // Opens on the same meal the home card shows: breakfast until it ends, dinner after.
    var meal by rememberSaveable { mutableStateOf(if (LocalTime.now() < BREAKFAST_ENDS) MealTab.BREAKFAST else MealTab.DINNER) }
    Column(
        Modifier
            .fillMaxSize()
            // Swiping left shows the next day, right the previous one; vertical scrolling is untouched (only
            // horizontal drags are claimed). The week arrows do the same for those who cannot swipe.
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
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.menu_title),
                Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.headlineMedium,
            )
            CityButton(state.city?.name.orEmpty(), onChangeCity)
        }

        // Month, week arrows and "Bugün".
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            WeekArrow(false, stringResource(R.string.menu_prev_week)) { onPickDay(state.selected.minusWeeks(1)) }
            Text(
                monthTitle(locale).format(state.selected).replaceFirstChar { it.titlecase(locale) },
                Modifier.weight(1f),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 15.sp),
                color = colors.text2,
            )
            WeekArrow(true, stringResource(R.string.menu_next_week)) { onPickDay(state.selected.plusWeeks(1)) }
        }
        WeekStrip(state, onPickDay, locale)
        if (!state.isToday) {
            TextButton(onClick = onToday, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(stringResource(R.string.menu_today), color = colors.primaryText, fontWeight = FontWeight.SemiBold)
            }
        }

        SegmentedChoice(
            options = listOf(MealTab.BREAKFAST to R.string.menu_breakfast, MealTab.DINNER to R.string.menu_dinner),
            selected = meal,
            onSelect = { meal = it },
        )

        val day = state.day
        when {
            state.monthEmpty -> EmptyMonth(state.city?.name.orEmpty())
            day != null -> {
                MealCard(if (meal == MealTab.BREAKFAST) day.breakfast else day.dinner)
                val knownDishes = remember(state.months) {
                    state.months.values.filterNotNull().flatMap { month ->
                        month.days.values.flatMap { d ->
                            listOfNotNull(d.breakfast, d.dinner).flatMap { it.items.flatten() }
                        }
                    }
                }
                FavoritePicker(day, knownDishes, favorites, onToggleFavorite)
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
        Text(
            stringResource(R.string.menu_disclaimer),
            Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodySmall,
            color = colors.text3,
        )
    }
}

/** The button under the menu and the sheet it opens: one tab to star the day's dishes, one for what is starred. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FavoritePicker(day: DayMenu, knownDishes: List<String>, favorites: Set<String>, onToggle: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    PillButton(
        stringResource(R.string.menu_favorite_button),
        onClick = { open = true },
        modifier = Modifier.fillMaxWidth(),
        kind = PillKind.TONAL,
    )
    if (!open) return
    val colors = YurtNetTheme.colors
    var showSaved by rememberSaveable { mutableStateOf(false) }
    // A favourite kept by an older version is a bare key: borrow its spelling from the menu.
    val saved = favorites
        .map { fav -> if (fav == Favorites.key(fav)) knownDishes.firstOrNull { Favorites.key(it) == fav } ?: fav else fav }
        .sorted()
    ModalBottomSheet(
        onDismissRequest = { open = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 10.dp, bottom = 24.dp),
        ) {
            Text(
                stringResource(R.string.menu_favorite_sheet_title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.menu_favorite_sheet_hint),
                Modifier.padding(top = 4.dp, end = 14.dp),
                style = MaterialTheme.typography.bodySmall,
                color = colors.text2,
            )
            SegmentedTextChoice(
                options = listOf(
                    false to stringResource(R.string.menu_favorite_tab_dishes),
                    true to if (saved.isEmpty()) stringResource(R.string.menu_favorite_tab_saved)
                    else stringResource(R.string.menu_favorite_tab_saved_count, saved.size),
                ),
                selected = showSaved,
                onSelect = { showSaved = it },
                modifier = Modifier.padding(top = 16.dp, end = 14.dp, bottom = 4.dp),
            )
            if (showSaved) {
                if (saved.isEmpty()) {
                    Text(
                        stringResource(R.string.menu_favorite_empty),
                        Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 28.dp, end = 14.dp),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.text2,
                    )
                }
                saved.forEach { dish -> DishStarRow(dish, starred = true, onToggle) }
            } else {
                for ((title, meal) in listOf(R.string.menu_dinner to day.dinner, R.string.menu_breakfast to day.breakfast)) {
                    val dishes = meal?.items.orEmpty().flatten().distinct()
                    if (dishes.isEmpty()) continue
                    Text(
                        stringResource(title),
                        Modifier.padding(top = 14.dp, bottom = 4.dp).semantics { heading() },
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.text2,
                    )
                    dishes.forEach { dish -> DishStarRow(dish, Favorites.matches(dish, favorites), onToggle) }
                }
            }
        }
    }
}

@Composable
private fun DishStarRow(dish: String, starred: Boolean, onToggle: (String) -> Unit) {
    val action = stringResource(if (starred) R.string.menu_favorite_remove else R.string.menu_favorite_add, dish)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Checkbox, onClickLabel = action) { onToggle(dish) }
            .semantics { contentDescription = action },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(dish, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(
                Icons.Filled.Star,
                contentDescription = null,
                Modifier.size(26.dp),
                tint = if (starred) FavoriteYellow else YurtNetTheme.colors.line2,
            )
        }
    }
}

private val FavoriteYellow = Color(0xFFFFC400)

@Composable
private fun CityButton(cityName: String, onChangeCity: () -> Unit) {
    val description = stringResource(R.string.menu_city_change, cityName)
    Surface(
        onClick = onChangeCity,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, YurtNetTheme.colors.line),
        modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = description },
    ) {
        Row(
            Modifier.padding(start = 14.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(cityName, Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.bodyMedium)
            Icon(YurtIcons.ChevronDown, contentDescription = null, Modifier.size(16.dp))
        }
    }
}

@Composable
private fun WeekArrow(forward: Boolean, description: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
        modifier = Modifier.size(48.dp).semantics { contentDescription = description },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                if (forward) YurtIcons.ChevronRight else YurtIcons.Back,
                contentDescription = null,
                Modifier.size(22.dp),
                tint = YurtNetTheme.colors.text2,
            )
        }
    }
}

/** Monday to Sunday of the selected day's week: weekday, date; the chosen one is filled with the accent. */
@Composable
private fun WeekStrip(state: MenuUiState, onPick: (LocalDate) -> Unit, locale: Locale) {
    val colors = YurtNetTheme.colors
    val dayFormat = dayTitle(locale)
    val monday = state.selected.with(DayOfWeek.MONDAY)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (i in 0..6) {
            val date = monday.plusDays(i.toLong())
            val on = date == state.selected
            val hasMenu = state.hasMenu(date)
            val label = stringResource(
                if (hasMenu) R.string.menu_cell_with_menu else R.string.menu_cell_without_menu,
                dayFormat.format(date),
            )
            Surface(
                onClick = { onPick(date) },
                shape = RoundedCornerShape(18.dp),
                color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                border = if (on) null else BorderStroke(if (date == state.today) 2.dp else 1.dp, if (date == state.today) MaterialTheme.colorScheme.primary else colors.line),
                modifier = Modifier.weight(1f).heightIn(min = 62.dp).semantics { contentDescription = label },
            ) {
                Column(
                    Modifier.clearAndSetSemantics { }.padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                ) {
                    Text(
                        date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = androidx.compose.ui.unit.TextUnit(12f, androidx.compose.ui.unit.TextUnitType.Sp)),
                        maxLines = 1,
                    )
                    Text(date.dayOfMonth.toString(), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun EmptyMonth(cityName: String) {
    val colors = YurtNetTheme.colors
    YCard(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceVariant, contentColor = colors.text2, modifier = Modifier.size(56.dp)) {
                Icon(YurtIcons.Calendar, contentDescription = null, Modifier.padding(15.dp))
            }
            Text(stringResource(R.string.menu_empty, cityName), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text(stringResource(R.string.menu_contribute), style = MaterialTheme.typography.bodyMedium, color = colors.text2, textAlign = TextAlign.Center)
            val context = LocalContext.current
            PillButton(stringResource(R.string.menu_contribute_button), onClick = { openUrl(context, MENU_CONTRIBUTE_URL) })
        }
    }
}

/** One meal: its name and calories on top, then the items as hairline-separated rows. */
@Composable
private fun MealCard(meal: Meal?) {
    val colors = YurtNetTheme.colors
    YCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
            if (meal?.kcal != null) {
                val description = stringResource(R.string.menu_kcal_description, meal.kcal!!)
                Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp), horizontalArrangement = Arrangement.End) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.semantics { contentDescription = description },
                    ) {
                        Text(
                            stringResource(R.string.menu_kcal, meal.kcal!!),
                            Modifier.padding(horizontal = 10.dp, vertical = 4.dp).clearAndSetSemantics { },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.text2,
                        )
                    }
                }
            }
            if (meal == null) {
                Text(stringResource(R.string.menu_meal_none), Modifier.padding(vertical = 14.dp), style = MaterialTheme.typography.bodyMedium)
            } else {
                meal.labels().forEachIndexed { i, label ->
                    if (i > 0 || meal.kcal != null) HorizontalDivider(color = colors.line)
                    Text(label, Modifier.fillMaxWidth().padding(vertical = 14.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
            }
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
    val colors = YurtNetTheme.colors
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.menu_city_title), Modifier.heightIn(min = 48.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        Text(stringResource(R.string.menu_city_hint), style = MaterialTheme.typography.bodyMedium, color = colors.text2)
        if (message != null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, colors.warn),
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
            shape = RoundedCornerShape(14.dp),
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
