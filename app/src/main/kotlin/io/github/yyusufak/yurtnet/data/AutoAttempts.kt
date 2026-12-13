package io.github.yyusufak.yurtnet.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.ReconnectPolicy
import kotlinx.coroutines.flow.first

/**
 * What the automatic logins (service and closed-app worker) have done lately: when the last one ran
 * ([atMs], wall clock, because it must survive process death and reboot) and how many failed in a row.
 * It carries [ReconnectPolicy]'s rate limit and back-off across runs and processes; the policy itself does the arithmetic.
 */
data class AutoAttempt(val atMs: Long?, val failures: Int) {

    /** The attempt followed by [result] ended at [nowMs]: success resets the count, a transient failure adds one. */
    fun after(result: LoginResult, nowMs: Long): AutoAttempt = AutoAttempt(
        nowMs,
        when (result) {
            LoginResult.Success -> 0
            is LoginResult.WrongCredentials -> failures // locked elsewhere; not a back-off matter
            is LoginResult.Rejected, is LoginResult.DeviceLimit, is LoginResult.Error -> failures + 1
        },
    )

    /** Too many failures in a row: automatic attempts stop until the user connects (or something succeeds). */
    fun gaveUp(policy: ReconnectPolicy = ReconnectPolicy()): Boolean = failures >= policy.maxFailures

    /**
     * A policy that continues from this state at time [now], in the clock of [now]. [wallNow] is the wall clock
     * the stored time refers to; a stored time in the future (the clock was set back) is ignored rather than
     * blocking logins for days.
     */
    fun policy(now: Long, wallNow: Long): ReconnectPolicy = ReconnectPolicy().also {
        val ageMs = atMs?.takeIf { t -> t <= wallNow }?.let { t -> wallNow - t }
        it.restore(ageMs?.let { age -> now - age }, failures)
    }

    companion object {
        val NONE = AutoAttempt(null, 0)
    }
}

/** DataStore home of [AutoAttempt]. Holds no credentials. */
class AutoAttempts(private val dataStore: DataStore<Preferences>) {

    suspend fun get(): AutoAttempt {
        val prefs = dataStore.data.first()
        return AutoAttempt(prefs[AT], prefs[FAILURES] ?: 0)
    }

    suspend fun set(attempt: AutoAttempt) {
        dataStore.edit {
            val at = attempt.atMs
            if (at == null) it.remove(AT) else it[AT] = at
            it[FAILURES] = attempt.failures
        }
    }

    /** A manual connect: the user acted, so earlier automatic failures no longer count. */
    suspend fun clear() {
        dataStore.edit {
            it.remove(AT)
            it.remove(FAILURES)
        }
    }

    private companion object {
        val AT = longPreferencesKey("auto_attempt_at")
        val FAILURES = intPreferencesKey("auto_attempt_failures")
    }
}
