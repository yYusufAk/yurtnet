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
 *
 * A second, weaker set holds profiles whose login was refused for a reason that is not recognised as a wrong
 * password ([LoginResult.Rejected]: `?error=true` with other wording, a locked account, ...). A refusal on the
 * credentials' side must not be retried either, but only by the automatic paths: the user may still try again
 * (Bağlan, widget), so the manual paths ignore this set ([isLocked] does not see it, [isAutoBlocked] does).
 */
class CredentialLock(private val dataStore: DataStore<Preferences>) {

    val lockedIds: Flow<Set<String>> = dataStore.data.map { it[KEY] ?: emptySet() }

    suspend fun isLocked(id: String): Boolean = id in lockedIds.first()

    /** True when the automatic paths must not log in with [id]: locked, or its login was refused (see [blockAuto]). */
    suspend fun isAutoBlocked(id: String): Boolean {
        val prefs = dataStore.data.first()
        return id in (prefs[KEY] ?: emptySet()) || id in (prefs[REFUSED] ?: emptySet())
    }

    /** True when only the automatic paths are held back for [id] (its login was refused, no wrong password). */
    suspend fun isRefused(id: String): Boolean = id in (dataStore.data.first()[REFUSED] ?: emptySet())

    /** Marks a login of [id] as refused (not a recognised wrong password): the automatic paths stop, the user can retry. */
    suspend fun blockAuto(id: String) {
        dataStore.edit { it[REFUSED] = (it[REFUSED] ?: emptySet()) + id }
    }

    suspend fun lock(id: String) {
        dataStore.edit { it[KEY] = (it[KEY] ?: emptySet()) + id }
    }

    /**
     * Lifts the lock (and the refusal block) of [id] and drops its pending-auto-login marker: after a successful manual login (or a
     * credential edit, or removal) a stale marker must not lock the profile again at the next service start.
     */
    suspend fun clear(id: String) {
        dataStore.edit { prefs ->
            val current = prefs[KEY] ?: emptySet()
            if (id in current) prefs[KEY] = current - id
            val refused = prefs[REFUSED] ?: emptySet()
            if (id in refused) prefs[REFUSED] = refused - id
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
        val REFUSED = stringSetPreferencesKey("credential_refused")
    }
}
