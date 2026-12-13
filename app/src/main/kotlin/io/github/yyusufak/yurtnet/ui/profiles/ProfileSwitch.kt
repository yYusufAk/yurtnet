package io.github.yyusufak.yurtnet.ui.profiles

import androidx.annotation.StringRes
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.ActiveSession
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.PortalApi
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.data.ProfileSource
import kotlinx.coroutines.CancellationException

/** What a switch ended with; the screen that started it turns this into its own state. */
data class SwitchOutcome(
    /** The portal session was (possibly) changed, i.e. other screens must re-read it. */
    val portalChanged: Boolean,
    @StringRes val message: Int? = null,
    val messageDetail: String? = null,
    /** The login with the new profile worked: the client it was made with, to read the fresh state. */
    val loggedInApi: PortalApi? = null,
    /** The portal refused the new profile's password. */
    val wrongCredentialsProfileId: String? = null,
    /** The account is open on another device; the sessions the portal lists. */
    val deviceLimit: List<ActiveSession>? = null,
)

/**
 * The one way to switch profiles, used by the Profiles screen and the profile chips on Home: end the current
 * portal session, select the new profile, log in with it. If the old session cannot be ended nothing else
 * happens (a second login on top of a live session would fail confusingly, and the profile is not selected). Must run
 * inside the portal gate. While the phone is not on the GSB Wi-Fi ([portal] is null) it only selects.
 *
 * After a successful login the quota and its alerts belong to the profile that was logged in: callers read the
 * state with [SwitchOutcome.loggedInApi] and save it for that profile's id.
 */
class ProfileSwitch(
    private val portal: suspend () -> PortalApi?,
    /** A login with this profile worked: its lock is lifted and auto-reconnect is (re)enabled. */
    private val onLoginSucceeded: suspend (profileId: String) -> Unit = {},
    /** The portal refused this profile's password: it gets the persistent lock the service respects. */
    private val onWrongCredentials: suspend (profileId: String) -> Unit = {},
    /** The portal refused the login for another reason: automatic logins stop for this profile. */
    private val onLoginRefused: suspend (profileId: String) -> Unit = {},
) {
    suspend fun switchTo(source: ProfileSource, id: String): SwitchOutcome {
        val target = source.profiles.value.firstOrNull { it.id == id } ?: return SwitchOutcome(false)
        val alreadySelected = source.selectedId.value == id
        val api = portal()
        if (api == null) {
            if (alreadySelected) return SwitchOutcome(false)
            return if (source.select(id)) {
                SwitchOutcome(false, message = R.string.msg_switched_not_on_gsb)
            } else {
                SwitchOutcome(false, message = R.string.msg_profile_action_failed)
            }
        }
        // A fresh read, not the last known status of a screen: it may be minutes old.
        var loggedOut = false
        when (api.state()) {
            is PortalState.LoggedIn -> {
                if (alreadySelected) return SwitchOutcome(false) // already logged in as this profile
                if (!api.logout()) return SwitchOutcome(false, message = R.string.msg_logout_failed)
                loggedOut = true
            }
            PortalState.LoginRequired -> Unit
            // Whether a session exists is unknown: touching it could do harm, so change nothing.
            is PortalState.Unknown -> return SwitchOutcome(false, message = R.string.msg_site_changed)
            is PortalState.Unreachable -> return SwitchOutcome(false, message = R.string.msg_unreachable)
        }
        if (!source.select(id)) return SwitchOutcome(loggedOut, message = R.string.msg_profile_action_failed)
        return when (val result = api.login(target.tc, target.password)) {
            LoginResult.Success -> {
                ignoringFailure { onLoginSucceeded(target.id) }
                SwitchOutcome(true, loggedInApi = api)
            }
            is LoginResult.WrongCredentials -> {
                ignoringFailure { onWrongCredentials(target.id) }
                SwitchOutcome(true, message = R.string.msg_wrong_password, wrongCredentialsProfileId = target.id)
            }
            // Ending the other session is the home screen's explicit, confirmed action; here the user is only told.
            is LoginResult.DeviceLimit ->
                SwitchOutcome(true, message = R.string.device_limit_message, deviceLimit = result.sessions)
            is LoginResult.Rejected -> {
                ignoringFailure { onLoginRefused(target.id) }
                SwitchOutcome(true, message = R.string.msg_login_rejected, messageDetail = result.message.ifBlank { null })
            }
            is LoginResult.Error -> SwitchOutcome(true, message = R.string.msg_connect_failed)
        }
    }

    /** The lock store failing must not break a login that already happened. */
    private suspend fun ignoringFailure(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Nothing sensible to do; the next login attempt sets or clears the lock again.
        }
    }
}
