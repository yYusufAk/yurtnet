package io.github.yyusufak.yurtnet.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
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

    /**
     * Lifts the lock of [id] and drops its pending-auto-login marker: after a successful manual login (or a
     * credential edit, or removal) a stale marker must not lock the profile again at the next service start.
     */
    suspend fun clear(id: String) {
        dataStore.edit { prefs ->
            val current = prefs[KEY] ?: emptySet()
            if (id in current) prefs[KEY] = current - id
            if (prefs[PENDING] == id) prefs.remove(PENDING)
        }
    }

    /**
     * Marker written right before an automatic login request and removed once its outcome is recorded. A marker
     * still there at service start means the process died mid-login: the outcome is unknown, so that profile is
     * treated as locked (fail closed).
     */
    suspend fun pendingAutoLogin(): String? = dataStore.data.first()[PENDING]

    suspend fun setPendingAutoLogin(id: String) {
        dataStore.edit { it[PENDING] = id }
    }

    suspend fun clearPendingAutoLogin() {
        dataStore.edit { it.remove(PENDING) }
    }

    private companion object {
        val PENDING = stringPreferencesKey("pending_auto_login")
        val KEY = stringSetPreferencesKey("credential_locks")
    }
}
