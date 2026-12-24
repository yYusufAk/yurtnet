package io.github.yyusufak.yurtnet.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.ActiveSession
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.PortalApi
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.core.Probe
import io.github.yyusufak.yurtnet.core.TakeOverResult
import io.github.yyusufak.yurtnet.data.Profile
import io.github.yyusufak.yurtnet.data.ProfileSource
import io.github.yyusufak.yurtnet.data.StateCache
import io.github.yyusufak.yurtnet.net.ConnState
import io.github.yyusufak.yurtnet.net.ConnectPlanner
import io.github.yyusufak.yurtnet.net.ConnectStep
import io.github.yyusufak.yurtnet.net.JoinPanel
import io.github.yyusufak.yurtnet.net.SuggestionStatus
import io.github.yyusufak.yurtnet.net.WifiAssist
import io.github.yyusufak.yurtnet.net.PortalGate
import io.github.yyusufak.yurtnet.ui.profiles.ProfileSwitch
import io.github.yyusufak.yurtnet.ui.profiles.SwitchOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Job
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
 * Device limit: when a login answer says the account is open on another device, [HomeUiState.deviceLimit] lists
 * that session. Ending it ([takeOver]) is only ever done on the user's explicit confirmation of that very session
 * in the UI; nothing else (service, worker, widget, start) calls it. The portal's own polling lives in [PortalApi.takeOver].
 *
 * One-tap connect: an explicit [connect] tap while not on GSB Wi-Fi (and only that tap: start, refresh and the
 * automation paths never do this) uses [wifiAssist] to get the user onto GSBWIFI: it asks the Activity (through
 * [effects]) to open the Wi-Fi panel or settings, registers the network suggestion, then waits up to [joinTimeoutMs]
 * for the GSB network to show up and logs in as usual. Tapping again, or leaving the screen ([cancelWait]),
 * cancels the wait. Without a [wifiAssist] the tap just reports "not on GSBWIFI".
 */
/** What the home screen's meal card shows. */
data class HomeMenu(val lines: List<String> = emptyList(), val breakfast: Boolean = false, val favorite: Boolean = false)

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
    /** Whether it is time to ask for a GitHub star, and the user's answer to the card (true = took them to GitHub). */
    starDue: Flow<Boolean> = flowOf(false),
    private val onStarAnswer: suspend (starred: Boolean) -> Unit = {},
    /** The meal for the home card; reads files only (no network). */
    private val menuPreview: suspend () -> HomeMenu = { HomeMenu() },
    /** Tops today's menu up (GitHub and the site, throttled by the repository); true when something new came. */
    private val menuRefresh: suspend () -> Boolean = { false },
    /** Told what the portal reads and logins reveal about the connection (the app-wide [ConnState], for the widget). */
    private val onConnState: (ConnState) -> Unit = {},
    /** The portal refused a login for another reason than a wrong password: automatic logins stop for that profile. */
    private val onLoginRefused: suspend (profileId: String) -> Unit = {},
    /** Wi-Fi helper for the one-tap connect; null = no joining help (the tap only reports "not on GSBWIFI"). */
    private val wifiAssist: WifiAssist? = null,
    /** How long the one-tap connect waits for GSBWIFI after the user was sent to the Wi-Fi screen. */
    private val joinTimeoutMs: Long = JOIN_TIMEOUT_MS,
    private val joinPollMs: Long = JOIN_POLL_MS,
    /**
     * True when this very Wi-Fi network was detected as GSBWIFI before and is still connected: a failed portal check
     * is then probably a slow answer, so it is repeated once ([joinRecheckMs] later) before any panel is opened.
     */
    private val likelyOnGsb: () -> Boolean = { false },
    private val joinRecheckMs: Long = JOIN_RECHECK_MS,
) : ViewModel() {

    private val _effects = Channel<HomeEffect>(Channel.BUFFERED)

    /** System screens to open; collected by the Activity (only while it is started). */
    val effects: Flow<HomeEffect> = _effects.receiveAsFlow()

    /** The same switch the Profiles screen uses: end the current session, select, log in with the new profile. */
    private val switcher = ProfileSwitch(portal, onLoginSucceeded, onWrongCredentials, onLoginRefused)

    private val _ui = MutableStateFlow(HomeUiState())
    val ui: StateFlow<HomeUiState> = _ui.asStateFlow()

    private var activeJob: Job? = null
    private var activeIsPassive = false

    init {
        viewModelScope.launch { observeProfiles() }
        viewModelScope.launch {
            disclaimerDismissed.catch { emit(true) }.collect { done -> _ui.update { it.copy(showDisclaimer = !done) } }
        }
        viewModelScope.launch {
            starDue.catch { emit(false) }.collect { due -> _ui.update { it.copy(showStar = due) } }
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

    /** True while the home screen is started; a Wi-Fi screen is never opened for a user who has already left. */
    @Volatile
    private var homeStarted = true

    fun onHomeStarted(started: Boolean) {
        homeStarted = started
    }

    /** Between the end of the wait and the login request: cancelling still prevents the login. */
    @Volatile
    private var cancellableBeforeLogin = false

    fun connect() {
        // A second tap while waiting for GSBWIFI cancels the wait.
        if (_ui.value.connectStage == ConnectStage.WAITING_FOR_GSB) {
            cancelWait()
            return
        }
        launchExclusive(userAction = true) {
            // The Wi-Fi help (panels, waiting) runs outside the gate: other portal work must not be blocked for a minute.
            try {
                if (ensureOnGsb()) gate.withPortal { doConnect() }
            } finally {
                cancellableBeforeLogin = false
            }
            onSessionChanged()
        }
    }

    /**
     * Ends a running "waiting for GSBWIFI" (second tap, or the user left the home screen), or the connect that
     * follows it as long as its login request has not been sent. No-op otherwise.
     */
    fun cancelWait() {
        val waiting = _ui.value.connectStage == ConnectStage.WAITING_FOR_GSB
        if (!waiting && !cancellableBeforeLogin) return
        // At once, not when the cancelled job gets to its finally: a new tap right now must start fresh.
        if (waiting) _ui.update { it.copy(connectStage = ConnectStage.IDLE, joinHint = null) }
        activeJob?.cancel()
    }

    private suspend fun gsbReachable(): Boolean = try {
        portal() != null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /**
     * True when the portal can be used now. Otherwise (explicit tap, off GSB) walks the user onto GSBWIFI and waits;
     * false when that was cancelled, timed out or there is no [wifiAssist]. Without an assist nothing is probed here:
     * [doConnect] then reports "not on GSBWIFI" as it always did.
     */
    private suspend fun ensureOnGsb(): Boolean {
        val assist = wifiAssist ?: return true
        if (gsbReachable()) return true
        if (likelyOnGsb()) {
            // We were on this network a moment ago: one slow portal answer must not open the Wi-Fi panel.
            delay(joinRecheckMs)
            if (gsbReachable()) return true
        }
        // The user left before we got here (the probes take seconds): no panel for someone who is not looking.
        if (!homeStarted) return false
        var step = ConnectPlanner.decide(onGsb = false, wifiEnabled = assist.isWifiEnabled(), sdkInt = assist.sdkInt)
        if (step !is ConnectStep.Join) return true
        if (step.enableDirectly && !ignoringFailureOr(false) { assist.enableWifi() }) step = ConnectPlanner.afterEnableFailed(step)
        // A refused or failing suggestion never blocks: the panel below is opened either way.
        val suggestion = if (step.suggest) ignoringFailureOr(null) { assist.suggestGsb() } else null
        // The user declined (or the system forbids) suggested networks: say why GSBWIFI will not join by itself.
        if (suggestion == SuggestionStatus.DISALLOWED) step = step.copy(hint = R.string.join_hint_suggestion_disallowed)
        when (step.panel) {
            JoinPanel.WIFI_PANEL -> _effects.trySend(HomeEffect.OpenWifiPanel)
            JoinPanel.WIFI_SETTINGS -> _effects.trySend(HomeEffect.OpenWifiSettings)
            JoinPanel.NONE -> Unit
        }
        onConnState(ConnState.NOT_ON_GSB)
        _ui.update {
            it.copy(busy = false, status = Status.NOT_ON_GSB, connectStage = ConnectStage.WAITING_FOR_GSB, joinHint = step.hint)
        }
        val joined = try {
            withTimeoutOrNull(joinTimeoutMs) {
                while (!gsbReachable()) delay(joinPollMs)
                true
            } == true
        } finally {
            // Also on cancellation: back to idle (launchExclusive clears busy). A job that was replaced by a new tap
            // must not reset the new job's waiting state.
            if (activeJob === currentCoroutineContext()[Job]) {
                _ui.update { it.copy(connectStage = ConnectStage.IDLE, joinHint = null) }
                // A panel request the Activity never picked up (it was stopped all along) belongs to this wait only:
                // it must not pop up whenever the app is next opened, maybe hours later.
                while (_effects.tryReceive().isSuccess) Unit
            }
        }
        if (!joined) {
            _ui.update { it.copy(connectStage = ConnectStage.TIMED_OUT, message = R.string.msg_gsb_join_timeout) }
            return false
        }
        _ui.update { it.copy(busy = true, status = Status.UNKNOWN) }
        cancellableBeforeLogin = true
        return true
    }

    private inline fun <T> ignoringFailureOr(fallback: T, block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        fallback
    }

    /**
     * The user confirmed ending the listed session [confirmed] (the one the dialog showed): logs in, ends that very
     * session if the portal still lists it, and logs in again until it works (about 30 s). UI-only entry point.
     */
    fun takeOver(confirmed: ActiveSession) = launchExclusive(userAction = true) {
        gate.withPortal { doTakeOver(confirmed) }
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

    /**
     * The last Wi-Fi network went away while the screen is shown: whatever the portal said before no longer applies.
     * No portal work (there is no Wi-Fi to ask). A running one-tap wait keeps polling and is left alone.
     */
    fun onWifiGone() {
        if (_ui.value.connectStage == ConnectStage.WAITING_FOR_GSB) return
        onConnState(ConnState.NOT_ON_GSB)
        _ui.update { it.copy(status = Status.NOT_ON_GSB, deviceLimit = null).withoutDisconnectNote() }
    }

    /** A Wi-Fi network appeared while the screen is shown: the same passive check as at start (never logs in). */
    fun onWifiJoined() {
        _ui.update { it.withoutDisconnectNote() }
        launchExclusive(userAction = false) { start() }
    }

    /**
     * The screen came back: Wi-Fi may have come or gone meanwhile, and the ON_START refresh skips a fresh cache
     * (< 5 min), so a status read before leaving could stay on screen. Reconciles it with what is there now.
     */
    fun onWifiPresence(present: Boolean) {
        if (!present) {
            if (_ui.value.status != Status.NOT_ON_GSB) onWifiGone()
        } else if (_ui.value.status == Status.NOT_ON_GSB) {
            onWifiJoined()
        }
    }

    private var menuJob: Job? = null

    /** Looks today's menu up again (Home entered or the app came back); lazily, never part of the cold start. */
    fun reloadMenuPreview() {
        menuJob?.cancel()
        menuJob = viewModelScope.launch {
            val menu = try {
                menuPreview()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                HomeMenu()
            }
            _ui.update { it.copy(menuLines = menu.lines, menuBreakfast = menu.breakfast, menuFavorite = menu.favorite) }
            val changed = try {
                menuRefresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false // offline or the like: what is on the phone stays
            }
            if (!changed) return@launch
            val fresh = try {
                menuPreview()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch
            }
            _ui.update { it.copy(menuLines = fresh.lines, menuBreakfast = fresh.breakfast, menuFavorite = fresh.favorite) }
        }
    }

    fun answerStar(starred: Boolean) {
        _ui.update { it.copy(showStar = false) }
        viewModelScope.launch {
            try {
                onStarAnswer(starred)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Only the "remember it" part failed; the card is gone for this session.
            }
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

    /**
     * A tap on a profile chip. The chip must not change the selection behind the portal session's back (the status
     * would say "connected" for the old account, its quota would be saved under the new one): it runs the same switch
     * as the Profiles screen, inside the gate. When the old session cannot be ended nothing is selected or logged in.
     */
    fun selectProfile(id: String) = launchExclusive(userAction = true) {
        if (id == _ui.value.selectedProfileId) return@launchExclusive
        val outcome = gate.withPortal { doSwitch(id) }
        if (outcome.portalChanged) onSessionChanged()
    }

    /**
     * The profile id whose selection change a chip switch handles itself: [observeProfiles] must not drop the quota
     * (or the offer) a second time, possibly after the switch already showed the new account's state.
     */
    @Volatile
    private var selectionHandledBySwitch: String? = null

    private suspend fun doSwitch(id: String): SwitchOutcome {
        val source = profiles()
        selectionHandledBySwitch = id
        val outcome = try {
            switcher.switchTo(source, id)
        } catch (e: Exception) {
            selectionHandledBySwitch = null
            throw e
        }
        if (source.selectedId.value != id) {
            selectionHandledBySwitch = null // nothing was selected: a later selection of this profile is not ours
        } else {
            // The quota on screen and in the cache belongs to the profile that was selected before.
            dropQuota()
            _ui.update { it.copy(deviceLimit = null) }
        }
        val api = outcome.loggedInApi
        if (api != null) {
            _ui.update { it.copy(wrongCredentialsProfileId = null, deviceLimit = null) }
            // The account that is logged in now is the one just selected: its quota is cached under its id.
            apply(api.state(), announce = true, profileId = id)
        } else {
            val limit = outcome.deviceLimit
            if (limit != null) onConnState(ConnState.LOGIN_REQUIRED)
            _ui.update {
                it.copy(
                    message = outcome.message,
                    messageDetail = outcome.messageDetail,
                    wrongCredentialsProfileId = outcome.wrongCredentialsProfileId ?: it.wrongCredentialsProfileId,
                    status = if (limit != null) Status.DEVICE_LIMIT else it.status,
                    deviceLimit = limit ?: it.deviceLimit,
                )
            }
        }
        return outcome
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
        if (userAction) {
            _ui.update { it.copy(busy = true, message = null, messageDetail = null, connectStage = ConnectStage.IDLE, joinHint = null) }
        }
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
        val state = api.state()
        if (state is PortalState.LoggedIn) {
            _ui.update { it.copy(wrongCredentialsProfileId = null, deviceLimit = null) }
            ignoringFailure { onLoginSucceeded(profile.id) }
            apply(state, announce = true, profileId = profile.id)
            return
        }
        // The point of no return of a one-tap connect: from the request on, cancelling would only hide its outcome.
        currentCoroutineContext().ensureActive()
        cancellableBeforeLogin = false
        handleLogin(api, profile, api.login(profile.tc, profile.password))
    }

    private suspend fun doTakeOver(confirmed: ActiveSession) {
        val api = gsbApi(announce = true, confirmGsb = false) ?: return
        val profile = selectedProfile()
        if (profile == null) {
            _ui.update { it.copy(message = R.string.msg_add_profile_first) }
            return
        }
        when (val result = api.takeOver(profile.tc, profile.password, confirmed)) {
            is TakeOverResult.Done -> handleLogin(api, profile, result.login, afterEnding = true)
            // The list changed under the dialog: nothing was ended; show what the portal lists now.
            is TakeOverResult.ListChanged -> _ui.update {
                it.copy(status = Status.DEVICE_LIMIT, deviceLimit = result.sessions, message = R.string.msg_end_other_list_changed)
            }
            TakeOverResult.EndFailed -> _ui.update { it.copy(message = R.string.msg_end_other_failed) }
        }
    }

    /** What a finished login means for the screen. [afterEnding]: it followed an explicit "end the other session". */
    private suspend fun handleLogin(api: PortalApi, profile: Profile, result: LoginResult, afterEnding: Boolean = false) {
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
            is LoginResult.DeviceLimit -> {
                onConnState(ConnState.LOGIN_REQUIRED)
                _ui.update {
                it.copy(
                    status = Status.DEVICE_LIMIT,
                    deviceLimit = result.sessions,
                    message = if (afterEnding) R.string.msg_end_other_still_open else null,
                )
                }
            }
            is LoginResult.Rejected -> {
                // Not a recognised wrong password, but a refusal all the same: nothing automatic retries it.
                ignoringFailure { onLoginRefused(profile.id) }
                _ui.update {
                    it.copy(message = R.string.msg_login_rejected, messageDetail = result.message.ifBlank { null }, deviceLimit = null)
                }
            }
            is LoginResult.Error -> _ui.update { it.copy(message = R.string.msg_connect_failed, deviceLimit = null) }
        }
    }

    private suspend fun doDisconnect() {
        val api = gsbApi(announce = true, confirmGsb = false) ?: return
        val profileId = selectedProfile()?.id
        if (api.logout()) {
            apply(api.state(), announce = true, profileId = profileId)
            // The portal session is closed, but with mobile data on Android moves to it at once and the phone stays
            // online: without a word Kes looks like it did nothing (seen live).
            if (_ui.value.status == Status.LOGIN_REQUIRED) _ui.update { it.copy(message = R.string.msg_disconnected_mobile_note) }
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
                // The offer belongs to a login on the dorm network: it is meaningless off it.
                it.copy(status = Status.NOT_ON_GSB, deviceLimit = null, message = if (announce) R.string.msg_not_on_gsb else it.message)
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
                _ui.update {
                    it.copy(
                        status = Status.CONNECTED, quotas = state.quotas, updatedAtMs = now, deviceLimit = null,
                    ).withoutJoinTimeout()
                }
                try {
                    cache.save(state, now, profileId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A cache that cannot be written only costs the instant start next time.
                }
            }
            // The offer card (deviceLimit) stays: a passive read of "not logged in" must not take away the offer the
            // user is about to use. A login result or a success replaces it.
            PortalState.LoginRequired -> {
                onConnState(ConnState.LOGIN_REQUIRED)
                // The card (if any) stays, but the strip tells what this read found: not logged in.
                _ui.update { it.copy(status = Status.LOGIN_REQUIRED).withoutJoinTimeout() }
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

    /**
     * A read that found us on GSBWIFI (logged in or not) makes the "could not connect to GSBWIFI" result of an earlier
     * wait obsolete: its banner and the "open Wi-Fi settings" button must not stay next to a "connected" status.
     */
    private fun HomeUiState.withoutJoinTimeout(): HomeUiState =
        if (connectStage != ConnectStage.TIMED_OUT) this
        else copy(connectStage = ConnectStage.IDLE, message = if (message == R.string.msg_gsb_join_timeout) null else message)

    /** The "signed out, mobile data may carry on" note of Kes is stale once Wi-Fi itself changed. */
    private fun HomeUiState.withoutDisconnectNote(): HomeUiState =
        if (message == R.string.msg_disconnected_mobile_note) copy(message = null) else this

    private companion object {
        const val JOIN_TIMEOUT_MS = 60_000L
        const val JOIN_POLL_MS = 2_000L
        const val JOIN_RECHECK_MS = 1_000L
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
                if (previous != null && selected != previous) {
                    if (selected != null && selected == selectionHandledBySwitch) {
                        selectionHandledBySwitch = null // a chip switch drops the quota and the offer itself
                    } else {
                        dropQuota()
                        _ui.update { it.copy(deviceLimit = null) } // the offer names the old profile's account
                    }
                }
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
