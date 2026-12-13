package io.github.yyusufak.yurtnet.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first

/** Keys of the quota alerts already shown (newest last), so each one is shown once per period. Holds no personal data. */
class SentAlerts(private val dataStore: DataStore<Preferences>) {

    suspend fun keys(): Set<String> = read(dataStore.data.first()).toSet()

    /** Remembers [keys] as shown; only the newest [MAX_KEYS] stay. */
    suspend fun add(keys: Collection<String>) {
        if (keys.isEmpty()) return
        dataStore.edit { prefs ->
            val merged = read(prefs).filterNot { it in keys } + keys
            prefs[SENT] = merged.takeLast(MAX_KEYS).joinToString(SEPARATOR)
        }
    }

    private fun read(prefs: Preferences): List<String> =
        prefs[SENT]?.split(SEPARATOR)?.filter { it.isNotEmpty() }.orEmpty()

    companion object {
        const val MAX_KEYS = 20
        private const val SEPARATOR = "\n"
        private val SENT = stringPreferencesKey("quota_alerts_sent")
    }
}
