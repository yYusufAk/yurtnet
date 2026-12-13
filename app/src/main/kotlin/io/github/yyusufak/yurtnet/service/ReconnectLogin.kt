package io.github.yyusufak.yurtnet.service

import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.PortalApi
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.data.Profile
import io.github.yyusufak.yurtnet.net.PortalGate
import java.io.IOException

/**
 * The login the service performs, wrapped in every re-check that matters because it may wait on the portal gate
 * while the user acts. Once the gate is ours it re-reads what the user did meanwhile:
 * - disconnected on purpose ([isPaused]) -> no login;
 * - switched profile -> no login with the stale one;
 * - the profile got locked (a manual try with a wrong password) -> no second try with the same password;
 * - already logged in (a manual connect won the race) -> no second login.
 * After a successful login the quota is read once and handed to [saveState] (inside the same gate hold).
 */
class ReconnectLogin(
    private val gate: PortalGate,
    private val portal: suspend () -> PortalApi?,
    private val selectedProfile: suspend () -> Profile?,
    private val isLocked: suspend (String) -> Boolean,
    private val isPaused: () -> Boolean,
    private val saveState: suspend (PortalState.LoggedIn) -> Unit,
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
                saveState(state)
                LoginResult.Success
            }
            PortalState.LoginRequired -> {
                val result = api.login(profile.tc, profile.password)
                if (result == LoginResult.Success) (api.state() as? PortalState.LoggedIn)?.let { saveState(it) }
                result
            }
            is PortalState.Unknown, is PortalState.Unreachable ->
                LoginResult.Error(IOException("portal state unknown"))
        }
    }
}
