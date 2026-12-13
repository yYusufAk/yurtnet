package io.github.yyusufak.yurtnet.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first

/**
 * Keys of the quota alerts already shown, so each one is shown once per period and profile. Stored as
 * "profileId|key" (the profile's random id, never the TC), newest last; the newest [MAX_KEYS] over all profiles
 * are kept. A null profile id (unknown) is the empty namespace.
 */
class SentAlerts(private val dataStore: DataStore<Preferences>) {

    /** The keys shown for [profileId], without the namespace. */
    suspend fun keys(profileId: String?): Set<String> {
        val prefix = prefix(profileId)
        return read(dataStore.data.first()).filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }.toSet()
    }

    /** Remembers [keys] as shown for [profileId]; only the newest [MAX_KEYS] stay. */
    suspend fun add(profileId: String?, keys: Collection<String>) {
        if (keys.isEmpty()) return
        val stored = keys.map { prefix(profileId) + it }
        dataStore.edit { prefs ->
            val merged = read(prefs).filterNot { it in stored } + stored
            prefs[SENT] = merged.takeLast(MAX_KEYS).joinToString(SEPARATOR)
        }
    }

    private fun prefix(profileId: String?) = "${profileId.orEmpty()}|"

    private fun read(prefs: Preferences): List<String> =
        prefs[SENT]?.split(SEPARATOR)?.filter { it.isNotEmpty() }.orEmpty()

    companion object {
        const val MAX_KEYS = 20
        private const val SEPARATOR = "\n"
        private val SENT = stringPreferencesKey("quota_alerts_sent")
    }
}
