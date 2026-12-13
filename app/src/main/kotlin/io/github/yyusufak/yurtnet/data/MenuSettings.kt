package io.github.yyusufak.yurtnet.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.yyusufak.yurtnet.core.Cities
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeParseException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * The meal menu's small memory in DataStore: the province the user picked, and for each (province, month) the day
 * of the last answer from the server plus its ETag. The menu holds no personal data; the province is the only
 * thing about the user kept here.
 */
class MenuSettings(private val dataStore: DataStore<Preferences>) {

    /** Key of the selected province (see [Cities]); null until the user has picked one. */
    val city: Flow<String?> =
        dataStore.data.map { prefs -> prefs[CITY]?.takeIf { Cities.byKey(it) != null } }.distinctUntilChanged()

    suspend fun setCity(key: String) {
        require(Cities.byKey(key) != null) { "Unknown city" }
        dataStore.edit { it[CITY] = key }
    }

    /** The day the server last gave a definite answer for this file (a download, "unchanged" or "not there"). */
    suspend fun lastFetch(city: String, month: YearMonth): LocalDate? =
        dataStore.data.first()[stringPreferencesKey("menu_fetched_${city}_$month")]?.let {
            try {
                LocalDate.parse(it)
            } catch (e: DateTimeParseException) {
                null
            }
        }

    suspend fun etag(city: String, month: YearMonth): String? =
        dataStore.data.first()[stringPreferencesKey("menu_etag_${city}_$month")]

    /** Remembers an answer in one write; a null [etag] forgets the old one. */
    suspend fun recordFetch(city: String, month: YearMonth, date: LocalDate, etag: String?) {
        dataStore.edit {
            it[stringPreferencesKey("menu_fetched_${city}_$month")] = date.toString()
            val key = stringPreferencesKey("menu_etag_${city}_$month")
            if (etag == null) it.remove(key) else it[key] = etag
        }
    }

    private companion object {
        val CITY = stringPreferencesKey("menu_city")
    }
}
