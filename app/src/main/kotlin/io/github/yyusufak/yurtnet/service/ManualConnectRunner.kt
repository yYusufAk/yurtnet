package io.github.yyusufak.yurtnet.service

import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.data.Profile

enum class ManualConnectOutcome { NO_PROFILE, LOCKED, NOT_ON_GSB, SUCCESS, WRONG_PASSWORD, DEVICE_LIMIT, FAILED }

/**
 * One connect the user asked for outside the app (the widget's Bağlan), free of Android so the order of the
 * steps is tested on the JVM. Unlike [AutoLoginRunner] it ignores the auto-login settings, Kes and the
 * back-off: those hold back what happens by itself, not what the user presses. The wrong-password lock still
 * holds (a second try with a refused password could lock the account): the user fixes the profile in the app.
 *
 * [login] is the checked, gate-protected login (see [ReconnectLogin]) which records a refused password in the
 * lock itself. [onLoggedIn] does what the in-app Bağlan does after a success (lift the lock and Kes, clear the
 * automatic failures, start the service).
 */
class ManualConnectRunner(
    private val selectedProfile: suspend () -> Profile?,
    private val isLocked: suspend (String) -> Boolean,
    /** The phone is on the GSB Wi-Fi at all (no portal request is made otherwise). */
    private val isGsb: suspend () -> Boolean,
    private val login: suspend (Profile) -> LoginResult,
    private val onLoggedIn: suspend (profileId: String) -> Unit,
    private val onWrongPassword: () -> Unit,
) {
    suspend fun run(): ManualConnectOutcome {
        val profile = selectedProfile() ?: return ManualConnectOutcome.NO_PROFILE
        if (isLocked(profile.id)) return ManualConnectOutcome.LOCKED
        if (!isGsb()) return ManualConnectOutcome.NOT_ON_GSB
        return when (login(profile)) {
            LoginResult.Success -> {
                onLoggedIn(profile.id)
                ManualConnectOutcome.SUCCESS
            }
            is LoginResult.WrongCredentials -> {
                onWrongPassword()
                ManualConnectOutcome.WRONG_PASSWORD
            }
            // Never ends the other session by itself: the app asks the user first.
            is LoginResult.DeviceLimit -> ManualConnectOutcome.DEVICE_LIMIT
            is LoginResult.Rejected, is LoginResult.Error -> ManualConnectOutcome.FAILED
        }
    }
}
