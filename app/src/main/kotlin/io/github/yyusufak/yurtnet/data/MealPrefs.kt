package io.github.yyusufak.yurtnet.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import io.github.yyusufak.yurtnet.core.Favorites
import java.time.LocalTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** One daily meal reminder: whether it is on and when it fires. */
data class Reminder(val enabled: Boolean, val time: LocalTime)

enum class MealKind(val defaultOn: Boolean, val defaultTime: LocalTime) {
    BREAKFAST(false, LocalTime.of(8, 0)),
    DINNER(true, LocalTime.of(15, 50)),
}

/** The meal reminders and the favourite dishes, in DataStore. */
class MealPrefs(private val dataStore: DataStore<Preferences>) {

    fun reminder(kind: MealKind): Flow<Reminder> = dataStore.data.map { prefs ->
        val minutes = prefs[timeKey(kind)]?.takeIf { it in 0 until 24 * 60 }
        Reminder(
            enabled = prefs[onKey(kind)] ?: kind.defaultOn,
            time = minutes?.let { LocalTime.of(it / 60, it % 60) } ?: kind.defaultTime,
        )
    }.distinctUntilChanged()

    suspend fun setEnabled(kind: MealKind, enabled: Boolean) {
        dataStore.edit { it[onKey(kind)] = enabled }
    }

    suspend fun setTime(kind: MealKind, time: LocalTime) {
        dataStore.edit { it[timeKey(kind)] = time.hour * 60 + time.minute }
    }

    /** The dishes the user starred, as the menu wrote them. Older versions stored only [Favorites.key]. */
    val favorites: Flow<Set<String>> = dataStore.data.map { it[FAVORITES] ?: emptySet() }.distinctUntilChanged()

    /** Stars [dish], or un-stars it (and any other favourite it matched) when it already is one. */
    suspend fun toggleFavorite(dish: String) {
        val key = Favorites.key(dish)
        if (key.isEmpty()) return
        dataStore.edit { prefs ->
            val now = prefs[FAVORITES] ?: emptySet()
            val matching = now.filter { val f = Favorites.key(it); f.isNotEmpty() && key.contains(f) }.toSet()
            prefs[FAVORITES] = if (matching.isEmpty()) now + dish.trim() else now - matching
        }
    }

    private fun onKey(kind: MealKind) = booleanPreferencesKey("meal_reminder_on_${kind.name.lowercase()}")
    private fun timeKey(kind: MealKind) = intPreferencesKey("meal_reminder_minutes_${kind.name.lowercase()}")

    private companion object {
        val FAVORITES = stringSetPreferencesKey("favorite_dishes")
    }
}
