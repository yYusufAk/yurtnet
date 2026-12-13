package io.github.yyusufak.yurtnet.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.ActiveSession
import io.github.yyusufak.yurtnet.core.EndSessionFailedException
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.PortalApi
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.core.Probe
import io.github.yyusufak.yurtnet.core.takeOverSession
import io.github.yyusufak.yurtnet.data.Profile
import io.github.yyusufak.yurtnet.data.ProfileSource
import io.github.yyusufak.yurtnet.data.StateCache
import io.github.yyusufak.yurtnet.net.ConnState
import io.github.yyusufak.yurtnet.net.PortalGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Home screen state. The first value comes from the on-disk cache, never from the network.
 *
 * [portal] yields a client bound to the GSB Wi-Fi network, or null when we are not on it; a null result ends
 * the action without any request. [profiles] is a suspend getter because the profile store is built off the
 * main thread. [onGsbConfirmed] fires on passive work (start, refresh) once a portal client was obtained, i.e. we
 * are on GSB Wi-Fi (it may start the auto-reconnect service, unless the user paused it). It does not fire for
 * Connect (see [onLoginSucceeded]) nor for Kes.
 * [probe] is the cheap connectivity check (null result = unknown); it is used on start when the cached quota
 * is fresh, so that opening the app does not cost a portal request. With a stale or empty cache one
 * `state()` call is made, which is also the quota fetch. Later [refresh] calls are throttled the same way.
 *
 * Every sequence of portal requests runs inside [gate], shared app-wide, so it never overlaps with another one
 * (e.g. a profile switch). User actions wait for the gate; passive work skips when it is taken, except a forced
 * [refresh], which waits. [portalChanged] emits when someone else changed the portal session (a profile switch);
 * the state is then re-read.
 *
 * Passive work (start, refresh) never clears or raises error banners; only user actions do.
 *
 * Device limit: when the portal says the account is open on another device, [HomeUiState.deviceLimit] lists that
 * session. Ending it ([endOtherSession]) is only ever done on the user's explicit confirmation in the UI; nothing
 * else (service, worker, widget, start) calls it. [pollWait] sleeps between the login retries that follow.
 */
class HomeViewModel(
    private val portal: suspend () -> PortalApi?,
    private val profiles: suspend () -> ProfileSource,
    private val cache: StateCache,
    private val clock: () -> Long,
    private val onGsbConfirmed: () -> Unit = {},
    checkOnStart: Boolean = true,
    private val probe: suspend () -> Probe? = { null },
    private val gate: PortalGate = PortalGate(),
    portalChanged: Flow<Unit> = emptyFlow(),
    /** Fired after a user connect or disconnect finished (also when it failed: the session may have changed). */
    private val onSessionChanged: () -> Unit = {},
    /** The user tapped Kes: the auto-reconnect service must stop and stay off until the next [onGsbConfirmed]. */
    private val onUserDisconnect: () -> Unit = {},
    /** The portal refused this profile's password (any login: lets the service never retry it). */
    private val onWrongCredentials: suspend (profileId: String) -> Unit = {},
    /** A user login with this profile worked: its lock is lifted and auto-reconnect is (re)enabled. */
    private val onLoginSucceeded: suspend (profileId: String) -> Unit = {},
    /** Ids of the profiles locked for a wrong password: the home screen keeps a banner up for each. */
    private val lockedIds: Flow<Set<String>> = flowOf(emptySet()),
    /** True once the user dismissed the first-run "not official" notice (default: nothing to show). */
    disclaimerDismissed: Flow<Boolean> = flowOf(true),
    private val onDisclaimerDismissed: suspend () -> Unit = {},
    /** Today's first two dinner items for the home card; reads files only (no network). Empty when there is none. */
    private val menuPreview: suspend () -> List<String> = { emptyList() },
    /** Told what the portal reads and logins reveal about the connection (the app-wide [ConnState], for the widget). */
    private val onConnState: (ConnState) -> Unit = {},
    /** Sleeps between the login retries after the other session was ended; tests pass a no-op. */
    private val pollWait: suspend (Long) -> Unit = { delay(it) },
) : ViewModel() {

    private val _ui = MutableStateFlow(HomeUiState())
    val ui: StateFlow<HomeUiState> = _ui.asStateFlow()

    private var activeJob: Job? = null
    private var activeIsPassive = false

    init {
        viewModelScope.launch { observeProfiles() }
        viewModelScope.launch {
            disclaimerDismissed.catch { emit(true) }.collect { done -> _ui.update { it.copy(showDisclaimer = !done) } }
        }
        viewModelScope.launch { portalChanged.collect { refresh(force = true) } }
        if (checkOnStart) {
            launchExclusive(userAction = false) {
                loadCache()
                start()
            }
        } else {
            viewModelScope.launch { loadCache() }
        }
    }

    fun connect() = launchExclusive(userAction = true) {
        gate.withPortal { doConnect() }
        onSessionChanged()
    }

    /**
     * The user confirmed ending the other device's session: ends it, then logs in with the selected profile
     * (retrying for about 30 s while the portal still lists the old session). UI-only entry point.
     */
    fun endOtherSession() = launchExclusive(userAction = true) {
        gate.withPortal { doEndOtherSession() }
        onSessionChanged()
    }

    fun disconnect() = launchExclusive(userAction = true) {
        // Before the gate: nothing may log back in between our logout and the service learning about it.
        onUserDisconnect()
        gate.withPortal { doDisconnect() }
        onSessionChanged()
    }

    /** Re-reads the portal unless the cached state is younger than 5 minutes; [force] skips that check. */
    fun refresh(force: Boolean = false) = launchExclusive(userAction = false) {
        if (!force && cacheIsFresh()) return@launchExclusive
        if (force) gate.withPortal { fetch() } else gate.tryWithPortal { fetch() }
    }

    private var menuJob: Job? = null

    /** Looks today's dinner up again (Home entered or the app came back); lazily, never part of the cold start. */
    fun reloadMenuPreview() {
        menuJob?.cancel()
        menuJob = viewModelScope.launch {
            val lines = try {
                menuPreview()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            _ui.update { it.copy(menuLines = lines) }
        }
    }

    fun dismissDisclaimer() {
        _ui.update { it.copy(showDisclaimer = false) }
        viewModelScope.launch {
            try {
                onDisclaimerDismissed()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Only the "remember it" part failed; the notice is gone for this session.
            }
        }
    }

    fun selectProfile(id: String) {
        viewModelScope.launch {
            try {
                if (!profiles().select(id)) _ui.update { it.copy(message = R.string.msg_connect_failed) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(message = R.string.msg_connect_failed) }
            }
        }
    }

    /**
     * Runs [block] unless another action is in flight, so double taps cannot send two logins. A user action
     * may take over from passive work (e.g. a slow start probe); passive work never displaces anything.
     * Only user actions touch busy/message up front; passive work raises busy itself when it really fetches.
     */
    private fun launchExclusive(userAction: Boolean, block: suspend () -> Unit) {
        val running = activeJob
        if (running?.isActive == true) {
            if (!(userAction && activeIsPassive)) return
            running.cancel()
        }
        if (userAction) _ui.update { it.copy(busy = true, message = null, messageDetail = null) }
        // Lazy so `activeJob` is set before the body can run (Main.immediate may run it to completion at once).
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (userAction) _ui.update { it.copy(message = R.string.msg_connect_failed) }
            } finally {
                if (activeJob === coroutineContext[Job]) _ui.update { it.copy(busy = false) }
            }
        }
        activeJob = job
        activeIsPassive = !userAction
        job.start()
    }

    private suspend fun start() {
        if (cacheIsFresh()) {
            val result = try {
                probe()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            when (result) {
                Probe.Online, Probe.OnlineUnverified -> _ui.update { it.copy(status = Status.CONNECTED) }
                Probe.CaptivePortal -> _ui.update { it.copy(status = Status.LOGIN_REQUIRED) }
                Probe.NoWifi -> _ui.update { it.copy(status = Status.NOT_ON_GSB) }
                null -> Unit
            }
        } else {
            gate.tryWithPortal { fetch() }
        }
    }

    private suspend fun doConnect() {
        // No GSB confirmation here: a login that fails (wrong password) must not start the service first.
        // [onLoginSucceeded] tells the service after the result is known.
        val api = gsbApi(announce = true, confirmGsb = false) ?: return
        val profile = selectedProfile()
        if (profile == null) {
            _ui.update { it.copy(message = R.string.msg_add_profile_first) }
            return
        }
        // Never log in blindly: a second login while this device is already online creates a device-limit situation.
        when (val state = api.state()) {
            is PortalState.LoggedIn -> {
                _ui.update { it.copy(wrongCredentialsProfileId = null, deviceLimit = null) }
                ignoringFailure { onLoginSucceeded(profile.id) }
                apply(state, announce = true, profileId = profile.id)
                return
            }
            // The portal's own answer is already known: sending the credentials again would land on the same page.
            is PortalState.DeviceLimit -> {
                handleLogin(api, profile, LoginResult.DeviceLimit(state.sessions), afterEnding = false)
                return
            }
            else -> Unit
        }
        handleLogin(api, profile, api.login(profile.tc, profile.password), afterEnding = false)
    }

    private suspend fun doEndOtherSession() {
        val api = gsbApi(announce = true, confirmGsb = false) ?: return
        val profile = selectedProfile()
        if (profile == null) {
            _ui.update { it.copy(message = R.string.msg_add_profile_first) }
            return
        }
        val result = api.takeOverSession(profile.tc, profile.password, wait = pollWait)
        handleLogin(api, profile, result, afterEnding = true)
    }

    /** What a finished login means for the screen. [afterEnding]: it followed an explicit "end the other session". */
    private suspend fun handleLogin(api: PortalApi, profile: Profile, result: LoginResult, afterEnding: Boolean) {
        when (result) {
            LoginResult.Success -> {
                _ui.update { it.copy(wrongCredentialsProfileId = null, deviceLimit = null) }
                ignoringFailure { onLoginSucceeded(profile.id) }
                apply(api.state(), announce = true, profileId = profile.id)
            }
            is LoginResult.WrongCredentials -> {
                ignoringFailure { onWrongCredentials(profile.id) }
                _ui.update {
                    it.copy(message = R.string.msg_wrong_password, wrongCredentialsProfileId = profile.id, deviceLimit = null)
                }
            }
            // Not a password problem: no lock. The screen offers to end the other session (the user decides).
            is LoginResult.DeviceLimit -> _ui.update {
                it.copy(
                    status = Status.DEVICE_LIMIT,
                    deviceLimit = result.sessions,
                    message = if (afterEnding) R.string.msg_end_other_still_open else null,
                )
            }
            is LoginResult.Rejected -> _ui.update {
                it.copy(message = R.string.msg_login_rejected, messageDetail = result.message.ifBlank { null }, deviceLimit = null)
            }
            is LoginResult.Error -> _ui.update {
                // Only a failed end request is "could not close"; later failures are plain connect failures.
                val endFailed = afterEnding && result.cause is EndSessionFailedException
                it.copy(message = if (endFailed) R.string.msg_end_other_failed else R.string.msg_connect_failed)
            }
        }
    }

    private suspend fun doDisconnect() {
        val api = gsbApi(announce = true, confirmGsb = false) ?: return
        val profileId = selectedProfile()?.id
        if (api.logout()) {
            apply(api.state(), announce = true, profileId = profileId)
        } else {
            _ui.update { it.copy(message = R.string.msg_disconnect_failed) }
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

    private suspend fun cacheIsFresh(): Boolean {
        val last = try {
            cache.last().first()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        return last != null && !cache.isStale(last.second, clock())
    }

    /** The one request that costs: portal state, which doubles as the quota fetch. */
    private suspend fun fetch() {
        _ui.update { it.copy(busy = true) }
        val profileId = selectedProfile()?.id // before the request: a switch while it runs cannot misattribute
        val api = gsbApi(announce = false) ?: return
        apply(api.state(), announce = false, profileId = profileId)
    }

    private suspend fun gsbApi(announce: Boolean, confirmGsb: Boolean = true): PortalApi? {
        val api = try {
            portal()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (api == null) {
            onConnState(ConnState.NOT_ON_GSB)
            _ui.update {
                it.copy(status = Status.NOT_ON_GSB, message = if (announce) R.string.msg_not_on_gsb else it.message)
            }
            return null
        }
        if (confirmGsb) onGsbConfirmed()
        return api
    }

    /** [profileId]: the profile this request was made for (captured before it), so the quota alerts stay per profile. */
    private suspend fun apply(state: PortalState, announce: Boolean, profileId: String?) {
        when (state) {
            is PortalState.LoggedIn -> {
                onConnState(ConnState.CONNECTED)
                val now = clock()
                _ui.update { it.copy(status = Status.CONNECTED, quotas = state.quotas, updatedAtMs = now, deviceLimit = null) }
                try {
                    cache.save(state, now, profileId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A cache that cannot be written only costs the instant start next time.
                }
            }
            PortalState.LoginRequired -> {
                onConnState(ConnState.LOGIN_REQUIRED)
                _ui.update { it.copy(status = Status.LOGIN_REQUIRED, deviceLimit = null) }
            }
            // The account is open elsewhere: a status and the end-it offer (a card, not an error banner).
            is PortalState.DeviceLimit -> {
                onConnState(ConnState.LOGIN_REQUIRED)
                _ui.update { it.copy(status = Status.DEVICE_LIMIT, deviceLimit = state.sessions) }
            }
            is PortalState.Unknown -> _ui.update {
                it.copy(status = Status.SITE_CHANGED, message = R.string.msg_site_changed)
            }
            // Quotas stay as they were: a failed fetch says nothing about them.
            is PortalState.Unreachable -> _ui.update {
                it.copy(status = Status.UNREACHABLE, message = if (announce) R.string.msg_unreachable else it.message)
            }
        }
    }

    private suspend fun dropQuota() {
        _ui.update { it.copy(quotas = emptyList(), updatedAtMs = null) }
        try {
            cache.clear()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Worst case the old quota reappears after a restart, until the next fetch replaces it.
        }
    }

    private suspend fun loadCache() {
        val last = try {
            cache.last().first()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        _ui.update {
            if (last == null) it.copy(cacheLoaded = true)
            else it.copy(quotas = last.first.quotas, updatedAtMs = last.second, cacheLoaded = true)
        }
    }

    private suspend fun selectedProfile(): Profile? {
        val source = profiles()
        val id = source.selectedId.value
        return source.profiles.value.firstOrNull { it.id == id }
    }

    private suspend fun observeProfiles() {
        try {
            val source = profiles()
            var previous: String? = null
            val locks = lockedIds.catch { emit(emptySet()) }
            combine(source.profiles, source.selectedId, source.loadFailed, locks) { list, selected, failed, locked ->
                val choices = list.map { ProfileChoice(it.id, it.alias) }
                Observed(choices, selected, failed, choices.filter { it.id in locked })
            }.collect { (choices, selected, failed, lockedChoices) ->
                // The quota on screen and in the cache belongs to the profile that was selected before.
                if (previous != null && selected != previous) dropQuota()
                previous = selected
                _ui.update {
                    it.copy(
                        profiles = choices,
                        selectedProfileId = selected,
                        profileAlias = choices.firstOrNull { c -> c.id == selected }?.alias,
                        profilesLoadFailed = failed,
                        profilesLoaded = true,
                        lockedProfiles = lockedChoices,
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _ui.update { it.copy(profilesLoadFailed = true, profilesLoaded = true) }
        }
    }
}

private data class Observed(
    val choices: List<ProfileChoice>,
    val selected: String?,
    val failed: Boolean,
    val locked: List<ProfileChoice>,
)
