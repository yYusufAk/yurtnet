package io.github.yyusufak.yurtnet.service

import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.PortalApi
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.data.Profile
import io.github.yyusufak.yurtnet.net.PortalGate
import java.io.IOException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * The login the service performs, wrapped in every re-check that matters because it may wait on the portal gate
 * while the user acts. Once the gate is ours it re-reads what the user did meanwhile:
 * - disconnected on purpose ([isPaused]) -> no login;
 * - switched profile -> no login with the stale one;
 * - the profile got locked (a manual try with a wrong password) -> no second try with the same password;
 * - already logged in (a manual connect won the race) -> no second login.
 * The login request and the recording of its outcome run non-cancellable. After a successful login the quota is read once and handed to [saveState] (inside the same gate hold).
 */
class ReconnectLogin(
    private val gate: PortalGate,
    private val portal: suspend () -> PortalApi?,
    private val selectedProfile: suspend () -> Profile?,
    private val isLocked: suspend (String) -> Boolean,
    private val isPaused: () -> Boolean,
    /** Receives the fetched quota with the id of the profile that was logged in. */
    private val saveState: suspend (PortalState.LoggedIn, profileId: String) -> Unit,
    /** Persists the lock of a profile whose password was refused. */
    private val lock: suspend (String) -> Unit = {},
    /** Persisted right before the login request; see [CredentialLock.pendingAutoLogin]. */
    private val markPending: suspend (String) -> Unit = {},
    private val clearPending: suspend () -> Unit = {},
) {
    suspend fun login(expected: Profile): LoginResult = gate.withPortal {
        if (isPaused()) return@withPortal LoginResult.Error(IOException("paused by user"))
        val profile = selectedProfile()
        if (profile == null || profile.id != expected.id) {
            return@withPortal LoginResult.Error(IOException("selected profile changed"))
        }
        if (isLocked(profile.id)) return@withPortal LoginResult.WrongCredentials("profile is locked")
        val api = portal() ?: return@withPortal LoginResult.Error(IOException("not on the GSB network"))
        when (val state = api.state()) {
            is PortalState.LoggedIn -> {
                saveState(state, profile.id)
                LoginResult.Success
            }
            PortalState.LoginRequired -> {
                // Failing to write the marker aborts before any request is sent (fail closed).
                markPending(profile.id)
                // The outcome of a sent login must be recorded even if the service is cancelled meanwhile
                // (Kes, Wi-Fi lost, setting off): otherwise a refused password would be forgotten and retried.
                withContext(NonCancellable) {
                    val result = api.login(profile.tc, profile.password)
                    if (result is LoginResult.WrongCredentials) lock(profile.id)
                    clearPending() // only after the outcome is safely recorded
                    if (result == LoginResult.Success) (api.state() as? PortalState.LoggedIn)?.let { saveState(it, profile.id) }
                    result
                }
            }
            is PortalState.Unknown, is PortalState.Unreachable ->
                LoginResult.Error(IOException("portal state unknown"))
        }
    }
}

/**
 * At service start: a leftover "pending auto login" marker means a login request was sent and the process died
 * before its outcome was recorded. The outcome (possibly "wrong password") is unknown, so the profile is locked
 * and the marker dropped. Returns true when that happened (the caller shows the alert and does not start).
 */
suspend fun failClosedOnPendingLogin(
    pending: suspend () -> String?,
    lock: suspend (String) -> Unit,
    clearPending: suspend () -> Unit,
): Boolean {
    val id = pending() ?: return false
    lock(id)
    clearPending()
    return true
}
