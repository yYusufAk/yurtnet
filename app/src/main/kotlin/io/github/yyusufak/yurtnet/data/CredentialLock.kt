package io.github.yyusufak.yurtnet.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Profiles whose password the portal refused. Kept on disk so it survives process death and reboot: retrying a
 * wrong password can lock the user's account, so nothing logs in automatically with a locked profile.
 * Holds profile ids only, never credentials. Cleared by a successful manual login, by removing the profile and
 * by editing its credentials.
 */
class CredentialLock(private val dataStore: DataStore<Preferences>) {

    val lockedIds: Flow<Set<String>> = dataStore.data.map { it[KEY] ?: emptySet() }

    suspend fun isLocked(id: String): Boolean = id in lockedIds.first()

    suspend fun lock(id: String) {
        dataStore.edit { it[KEY] = (it[KEY] ?: emptySet()) + id }
    }

    suspend fun clear(id: String) {
        dataStore.edit { prefs ->
            val current = prefs[KEY] ?: return@edit
            if (id in current) prefs[KEY] = current - id
        }
    }

    private companion object {
        val KEY = stringSetPreferencesKey("credential_locks")
    }
}
