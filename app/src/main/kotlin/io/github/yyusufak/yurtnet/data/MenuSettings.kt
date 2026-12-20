package io.github.yyusufak.yurtnet.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.yyusufak.yurtnet.core.Cities
import java.time.YearMonth
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * The meal menu's small memory in DataStore: the province the user picked, for each (province, month) the period
 * (see `MenuRepository.period`) of the last answer from GitHub plus its ETag, and for each province the period of the
 * last visit to the site's day pages. The menu holds no personal data; the province is the only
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

    /** The period in which the server last gave a definite answer for this file (a download, "unchanged" or "not there"). */
    suspend fun lastFetch(city: String, month: YearMonth): String? =
        dataStore.data.first()[stringPreferencesKey("menu_fetched_${city}_$month")]

    /** The period of the last visit to the day pages of [city], whatever came of it. */
    suspend fun lastLive(city: String): String? = dataStore.data.first()[stringPreferencesKey("menu_live_$city")]

    suspend fun recordLive(city: String, period: String) {
        dataStore.edit { it[stringPreferencesKey("menu_live_$city")] = period }
    }

    suspend fun etag(city: String, month: YearMonth): String? =
        dataStore.data.first()[stringPreferencesKey("menu_etag_${city}_$month")]

    /** Remembers an answer in one write; a null [etag] forgets the old one. */
    suspend fun recordFetch(city: String, month: YearMonth, period: String, etag: String?) {
        dataStore.edit {
            it[stringPreferencesKey("menu_fetched_${city}_$month")] = period
            val key = stringPreferencesKey("menu_etag_${city}_$month")
            if (etag == null) it.remove(key) else it[key] = etag
        }
    }

    private companion object {
        val CITY = stringPreferencesKey("menu_city")
    }
}
