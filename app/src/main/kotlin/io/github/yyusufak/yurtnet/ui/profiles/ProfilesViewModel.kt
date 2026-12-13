package io.github.yyusufak.yurtnet.ui.profiles

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.PortalApi
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.data.ProfileException
import io.github.yyusufak.yurtnet.data.ProfileStore
import io.github.yyusufak.yurtnet.net.PortalGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A profile as the list shows it. The password never leaves the store; the TC is masked. */
data class ProfileItem(val id: String, val alias: String, val maskedTc: String)

data class ProfilesUiState(
    val profiles: List<ProfileItem> = emptyList(),
    val selectedId: String? = null,
    /** A profile switch is running (logout, select, login). */
    val busy: Boolean = false,
    @StringRes val message: Int? = null,
    val messageDetail: String? = null,
    /** Why the add form was refused (string resource). */
    @StringRes val formError: Int? = null,
    /** Bumped after each successful add so the form can clear itself. */
    val formVersion: Int = 0,
    /** Set when the portal refused this profile's password; the persistent lock lives in CredentialLock. */
    val wrongCredentialsProfileId: String? = null,
    val loadFailed: Boolean = false,
    val loaded: Boolean = false,
    /** Profiles whose password the portal refused (CredentialLock): auto-reconnect is off for them. */
    val lockedIds: Set<String> = emptySet(),
    /** Why the edit dialog was refused (string resource). */
    @StringRes val editError: Int? = null,
    /** Bumped after each successful edit so the dialog can close itself. */
    val editVersion: Int = 0,
)

private data class ProfilesSnapshot(
    val items: List<ProfileItem>,
    val selected: String?,
    val failed: Boolean,
    val locked: Set<String>,
)

/** Last four digits only: "•••••••8901". */
fun maskTc(tc: String): String = "•".repeat((tc.length - 4).coerceAtLeast(0)) + tc.takeLast(4)

/**
 * Add, remove and switch login profiles. Switching to another profile means: end the current portal session,
 * select the new profile, log in with it. If the old session cannot be ended nothing else happens (a second
 * login on top of a live session would fail confusingly).
 *
 * [portal] yields a client bound to the GSB Wi-Fi network, or null when we are not on it (then switching only
 * selects the profile and makes no request). [store] is a suspend getter because the profile store is built off
 * the main thread. The portal requests of a switch run inside [gate], shared with the home screen, so they never
 * overlap with its requests; a user action waits for the gate. [onPortalChanged] fires, after the gate is
 * released, when the portal session or the profile list changed so the home screen re-reads the state.
 * [defaultAlias] names a profile added without alias (argument: its number; the first unused number is taken).
 */
class ProfilesViewModel(
    private val portal: suspend () -> PortalApi?,
    private val store: suspend () -> ProfileStore,
    private val gate: PortalGate = PortalGate(),
    private val onPortalChanged: () -> Unit = {},
    private val defaultAlias: (Int) -> String = { "Profil $it" },
    /** The portal refused this profile's password: it gets the persistent lock the service respects. */
    private val onWrongCredentials: suspend (profileId: String) -> Unit = {},
    /** A login with this profile worked: its lock is lifted. */
    private val onLoginSucceeded: suspend (profileId: String) -> Unit = {},
    /** The profile was deleted: its lock goes with it. */
    private val onProfileRemoved: suspend (profileId: String) -> Unit = {},
    /** The profile's password was changed: its lock is lifted so auto-reconnect can resume. */
    private val onPasswordEdited: suspend (profileId: String) -> Unit = {},
    /** Ids of the profiles locked for a wrong password (AppContainer.credentialLock.lockedIds). */
    private val lockedIds: Flow<Set<String>> = flowOf(emptySet()),
) : ViewModel() {

    private val _ui = MutableStateFlow(ProfilesUiState())
    val ui: StateFlow<ProfilesUiState> = _ui.asStateFlow()

    private var switchJob: Job? = null
    private var addJob: Job? = null
    private var editJob: Job? = null

    init {
        viewModelScope.launch { observe() }
    }

    fun add(alias: String, tc: String, password: String) {
        if (addJob?.isActive == true) return // double taps must not add twice
        addJob = viewModelScope.launch {
            try {
                val source = store()
                val taken = source.profiles.value.map { it.alias }.toSet()
                val name = alias.trim().ifEmpty {
                    generateSequence(1) { it + 1 }.map(defaultAlias).first { it !in taken }
                }
                source.add(name, tc, password)
                    .onSuccess { _ui.update { it.copy(formError = null, formVersion = it.formVersion + 1) } }
                    .onFailure { e -> _ui.update { it.copy(formError = formErrorFor(e)) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(message = R.string.msg_profile_action_failed) }
            }
        }
    }

    /**
     * Edits an existing profile (the TC is immutable). A blank [alias] keeps the current one; a blank [password]
     * keeps the current password. Only a new password lifts the profile's lock: renaming must not re-enable
     * auto-login with a password the portal refused.
     */
    fun update(id: String, alias: String, password: String) {
        if (editJob?.isActive == true) return
        editJob = viewModelScope.launch {
            try {
                val source = store()
                val current = source.profiles.value.firstOrNull { it.id == id }
                if (current == null) {
                    _ui.update { it.copy(editError = R.string.msg_profile_action_failed) }
                    return@launch
                }
                val passwordChanged = password.isNotBlank()
                val saved = source.update(
                    id,
                    alias.trim().ifEmpty { current.alias },
                    if (passwordChanged) password else current.password,
                )
                if (!saved) {
                    _ui.update { it.copy(editError = R.string.msg_profile_save_failed) }
                    return@launch
                }
                if (passwordChanged) {
                    ignoringFailure { onPasswordEdited(id) }
                    _ui.update { if (it.wrongCredentialsProfileId == id) it.copy(wrongCredentialsProfileId = null) else it }
                }
                _ui.update { it.copy(editError = null, editVersion = it.editVersion + 1) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(editError = R.string.msg_profile_action_failed) }
            }
        }
    }

    fun clearEditError() = _ui.update { it.copy(editError = null) }

    fun remove(id: String) {
        if (_ui.value.busy) return // the profile may be the one being switched to
        viewModelScope.launch {
            try {
                if (store().remove(id)) {
                    ignoringFailure { onProfileRemoved(id) }
                    onPortalChanged() // the selected profile may have changed under the home screen
                } else {
                    _ui.update { it.copy(message = R.string.msg_profile_action_failed) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(message = R.string.msg_profile_action_failed) }
            }
        }
    }

    fun switchTo(id: String) {
        if (switchJob?.isActive == true) return // double taps must not send two logins
        _ui.update { it.copy(busy = true, message = null, messageDetail = null) }
        // Lazy so `switchJob` is set before the body can run (Main.immediate may run it to completion at once).
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                // The home screen is told only after the gate is free, or its forced re-read would wait for us.
                if (gate.withPortal { doSwitch(id) }) onPortalChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(message = R.string.msg_connect_failed) }
            } finally {
                _ui.update { it.copy(busy = false) }
            }
        }
        switchJob = job
        job.start()
    }

    fun dismissMessage() = _ui.update { it.copy(message = null, messageDetail = null) }

    /** Returns true when the portal session was (possibly) changed, i.e. the home screen must re-read it. */
    private suspend fun doSwitch(id: String): Boolean {
        val source = store()
        val target = source.profiles.value.firstOrNull { it.id == id } ?: return false
        val alreadySelected = source.selectedId.value == id
        val api = portal()
        if (api == null) {
            if (alreadySelected) return false
            if (source.select(id)) {
                _ui.update { it.copy(message = R.string.msg_switched_not_on_gsb) }
            } else {
                _ui.update { it.copy(message = R.string.msg_profile_action_failed) }
            }
            return false
        }
        // A fresh read, not the home screen's last known status: it may be minutes old.
        var loggedOut = false
        when (api.state()) {
            is PortalState.LoggedIn -> {
                if (alreadySelected) return false // already logged in as this profile
                if (!api.logout()) {
                    _ui.update { it.copy(message = R.string.msg_logout_failed) }
                    return false
                }
                loggedOut = true
            }
            // No session of ours to end: this device is not logged in (the account is open elsewhere).
            PortalState.LoginRequired, is PortalState.DeviceLimit -> Unit
            // Whether a session exists is unknown: touching it could do harm, so change nothing.
            is PortalState.Unknown -> {
                _ui.update { it.copy(message = R.string.msg_site_changed) }
                return false
            }
            is PortalState.Unreachable -> {
                _ui.update { it.copy(message = R.string.msg_unreachable) }
                return false
            }
        }
        if (!source.select(id)) {
            _ui.update { it.copy(message = R.string.msg_profile_action_failed) }
            return loggedOut
        }
        when (val result = api.login(target.tc, target.password)) {
            LoginResult.Success -> {
                _ui.update { it.copy(wrongCredentialsProfileId = null) }
                ignoringFailure { onLoginSucceeded(target.id) }
            }
            is LoginResult.WrongCredentials -> {
                ignoringFailure { onWrongCredentials(target.id) }
                _ui.update { it.copy(message = R.string.msg_wrong_password, wrongCredentialsProfileId = target.id) }
            }
            // Ending the other session is the home screen's explicit, confirmed action; here the user is only told.
            is LoginResult.DeviceLimit -> _ui.update { it.copy(message = R.string.device_limit_message) }
            is LoginResult.Rejected -> _ui.update {
                it.copy(message = R.string.msg_login_rejected, messageDetail = result.message.ifBlank { null })
            }
            is LoginResult.Error -> _ui.update { it.copy(message = R.string.msg_connect_failed) }
        }
        return true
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

    @StringRes
    private fun formErrorFor(e: Throwable): Int = when (e) {
        is ProfileException.InvalidTc -> R.string.err_tc_length
        is ProfileException.BlankPassword -> R.string.err_password_blank
        else -> R.string.msg_profile_save_failed
    }

    private suspend fun observe() {
        try {
            val source = store()
            val locks = lockedIds.catch { emit(emptySet()) }
            combine(source.profiles, source.selectedId, source.loadFailed, locks) { list, selected, failed, locked ->
                ProfilesSnapshot(list.map { ProfileItem(it.id, it.alias, maskTc(it.tc)) }, selected, failed, locked)
            }.collect { snap ->
                _ui.update {
                    it.copy(
                        profiles = snap.items,
                        selectedId = snap.selected,
                        loadFailed = snap.failed,
                        lockedIds = snap.locked,
                        loaded = true,
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _ui.update { it.copy(loadFailed = true, loaded = true) }
        }
    }
}
