package io.github.yyusufak.yurtnet.ui.home

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.ActiveSession
import io.github.yyusufak.yurtnet.core.ActivityPage
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.PackageType
import io.github.yyusufak.yurtnet.core.PortalApi
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.core.Probe
import io.github.yyusufak.yurtnet.core.QuotaPackage
import io.github.yyusufak.yurtnet.core.TakeOverResult
import io.github.yyusufak.yurtnet.data.Profile
import io.github.yyusufak.yurtnet.data.ProfileSource
import io.github.yyusufak.yurtnet.data.StateCache
import io.github.yyusufak.yurtnet.net.PortalGate
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    @Before fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private class MemoryDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    private class FakeProfiles(
        list: List<Profile> = emptyList(),
        selected: String? = list.firstOrNull()?.id,
        failed: Boolean = false,
    ) : ProfileSource {
        override val profiles = MutableStateFlow(list)
        override val selectedId = MutableStateFlow(selected)
        override val loadFailed = MutableStateFlow(failed)
        var selectFails = false
        override suspend fun select(id: String): Boolean {
            if (selectFails) error("disk")
            selectedId.value = id
            return true
        }
    }

    private class FakePortal(
        var state: PortalState = PortalState.LoginRequired,
        var login: LoginResult = LoginResult.Success,
        var logoutOk: Boolean = true,
        private val delayMs: Long = 0,
        /** What state() says until a login worked (the portal is not yet logged in before Connect). */
        var preLogin: PortalState? = null,
    ) : PortalApi {
        val calls = mutableListOf<String>()
        var stateFails = false
        private var loggedInNow = false
        override suspend fun state(): PortalState {
            calls += "state"
            if (delayMs > 0) delay(delayMs)
            if (stateFails) error("boom")
            return if (!loggedInNow && preLogin != null) preLogin!! else state
        }

        override suspend fun login(tc: String, password: String): LoginResult {
            calls += "login:$tc:$password"
            if (login == LoginResult.Success) loggedInNow = true
            return login
        }

        override suspend fun logout(): Boolean {
            calls += "logout"
            return logoutOk
        }

        /** What takeOver answers; it also records the confirmed MAC it was asked to end. */
        var takeOverAnswer: TakeOverResult = TakeOverResult.Done(LoginResult.Success)
        var confirmedMacs = mutableListOf<String>()
        override suspend fun takeOver(tc: String, password: String, confirmed: ActiveSession): TakeOverResult {
            calls += "takeOver:$tc:$password"
            confirmedMacs += confirmed.mac
            if (takeOverAnswer == TakeOverResult.Done(LoginResult.Success)) loggedInNow = true
            return takeOverAnswer
        }

        override suspend fun activities(): ActivityPage? = null
    }

    private val quota = QuotaPackage(
        PackageType.TOTAL, 2048.0, 422.0, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), 86_400,
    )
    private val loggedIn = PortalState.LoggedIn("Ad Soyad", listOf(quota))
    private val alice = Profile("a", "Ali", "11111111111", "pwA")
    private val bob = Profile("b", "Bob", "22222222222", "pwB")
    private val now = 10_000_000L

    private fun vm(
        portal: PortalApi?,
        profiles: ProfileSource = FakeProfiles(listOf(alice)),
        cache: StateCache = StateCache(MemoryDataStore()),
        checkOnStart: Boolean = false,
        onGsb: () -> Unit = {},
        providerCalls: MutableList<Unit>? = null,
        probe: suspend () -> Probe? = { null },
        gate: PortalGate = PortalGate(),
        portalChanged: Flow<Unit> = emptyFlow(),
        onSessionChanged: () -> Unit = {},
        onUserDisconnect: () -> Unit = {},
        onWrongCredentials: suspend (String) -> Unit = {},
        onLoginSucceeded: suspend (String) -> Unit = {},
        lockedIds: Flow<Set<String>> = kotlinx.coroutines.flow.flowOf(emptySet()),
        disclaimerDismissed: Flow<Boolean> = kotlinx.coroutines.flow.flowOf(true),
        menuPreview: suspend () -> List<String> = { emptyList() },
        onDisclaimerDismissed: suspend () -> Unit = {},
        onConnState: (io.github.yyusufak.yurtnet.net.ConnState) -> Unit = {},
        onLoginRefused: suspend (String) -> Unit = {},
    ) = HomeViewModel(
        portal = { providerCalls?.add(Unit); portal },
        probe = probe,
        profiles = { profiles },
        cache = cache,
        clock = { now },
        onGsbConfirmed = onGsb,
        checkOnStart = checkOnStart,
        gate = gate,
        portalChanged = portalChanged,
        onSessionChanged = onSessionChanged,
        onUserDisconnect = onUserDisconnect,
        onWrongCredentials = onWrongCredentials,
        onLoginSucceeded = onLoginSucceeded,
        lockedIds = lockedIds,
        disclaimerDismissed = disclaimerDismissed,
        onDisclaimerDismissed = onDisclaimerDismissed,
        menuPreview = { HomeMenu(menuPreview()) },
        onConnState = onConnState,
        onLoginRefused = onLoginRefused,
    )

    private fun TestScope.settle() = advanceUntilIdle()

    @Test fun lockedProfilesGetABannerUntilTheLockIsLifted() = runTest {
        val locks = MutableStateFlow(emptySet<String>())
        val v = vm(null, FakeProfiles(listOf(alice, bob)), lockedIds = locks)
        settle()
        assertTrue(v.ui.value.lockedProfiles.isEmpty())
        locks.value = setOf("b", "ghost") // an id without a profile is ignored
        settle()
        assertEquals(listOf(ProfileChoice("b", "Bob")), v.ui.value.lockedProfiles)
        locks.value = emptySet()
        settle()
        assertTrue(v.ui.value.lockedProfiles.isEmpty())
    }

    @Test fun disclaimerShownOnFirstRunUntilDismissed() = runTest {
        val dismissed = MutableStateFlow(false)
        val saved = mutableListOf<Unit>()
        val v = vm(null, disclaimerDismissed = dismissed, onDisclaimerDismissed = { saved += Unit; dismissed.value = true })
        settle()
        assertTrue(v.ui.value.showDisclaimer)
        v.dismissDisclaimer()
        assertFalse(v.ui.value.showDisclaimer)
        settle()
        assertEquals(1, saved.size)
        assertFalse(v.ui.value.showDisclaimer)
    }

    @Test fun menuPreviewIsNotLoadedUntilAsked() = runTest {
        var asked = 0
        val v = vm(null, menuPreview = { asked++; listOf("A", "B") })
        settle()
        assertEquals(0, asked)
        assertNull(v.ui.value.menuLines)
        v.reloadMenuPreview()
        settle()
        assertEquals(listOf("A", "B"), v.ui.value.menuLines)
    }

    @Test fun menuPreviewFailureMeansNoMenu() = runTest {
        val v = vm(null, menuPreview = { error("disk") })
        v.reloadMenuPreview()
        settle()
        assertEquals(emptyList<String>(), v.ui.value.menuLines)
    }

    @Test fun menuPreviewFollowsTheLatestLookup() = runTest {
        var lines = listOf("Old")
        val v = vm(null, menuPreview = { delay(100); lines })
        v.reloadMenuPreview()
        lines = listOf("New")
        v.reloadMenuPreview() // the first one is cancelled
        settle()
        assertEquals(listOf("New"), v.ui.value.menuLines)
    }

    @Test fun disclaimerStaysHiddenOnLaterRuns() = runTest {
        val v = vm(null, disclaimerDismissed = kotlinx.coroutines.flow.flowOf(true))
        settle()
        assertFalse(v.ui.value.showDisclaimer)
    }

    @Test fun showsCacheImmediately() = runTest {
        val cache = StateCache(MemoryDataStore())
        cache.save(loggedIn, now - 6 * 60_000) // stale: the portal will be asked
        val vm = vm(FakePortal(state = loggedIn, delayMs = 2_000), cache = cache, checkOnStart = true)
        assertFalse(vm.ui.value.cacheLoaded)
        runCurrent()
        // The portal is still 2 s away, yet the cached quota is already on screen.
        assertTrue(vm.ui.value.cacheLoaded)
        assertEquals(listOf(quota), vm.ui.value.quotas)
        assertEquals(now - 6 * 60_000, vm.ui.value.updatedAtMs)
        assertTrue(vm.ui.value.busy)
        settle()
        assertEquals(Status.CONNECTED, vm.ui.value.status)
        assertFalse(vm.ui.value.busy)
    }

    @Test fun notOnGsbMessage() = runTest {
        val providerCalls = mutableListOf<Unit>()
        val vm = vm(portal = null, providerCalls = providerCalls)
        vm.connect()
        settle()
        assertEquals(Status.NOT_ON_GSB, vm.ui.value.status)
        assertEquals(R.string.msg_not_on_gsb, vm.ui.value.message)
        assertEquals(1, providerCalls.size) // asked for a Wi-Fi bound client, got none, nothing else happened
    }

    @Test fun notOnGsbMakesNoPortalCall() = runTest {
        val api = FakePortal(state = loggedIn, preLogin = PortalState.LoginRequired)
        var onWifi = false
        var gsb = 0
        val vm = HomeViewModel(
            portal = { if (onWifi) api else null },
            profiles = { FakeProfiles(listOf(alice)) },
            cache = StateCache(MemoryDataStore()),
            clock = { now },
            onGsbConfirmed = { gsb++ },
            checkOnStart = false,
        )
        vm.connect(); settle()
        vm.disconnect(); settle()
        vm.refresh(force = true); settle()
        assertTrue(api.calls.isEmpty())
        assertEquals(0, gsb)
        assertEquals(R.string.msg_not_on_gsb, vm.ui.value.message)
        // Control: the same view model does use the portal once we are on the network.
        onWifi = true
        vm.connect(); settle()
        assertEquals(listOf("state", "login:11111111111:pwA", "state"), api.calls)
        assertEquals(0, gsb) // Connect reports through onLoginSucceeded, not the passive sighting
    }

    @Test fun connectUsesSelectedProfile() = runTest {
        val api = FakePortal(state = loggedIn, preLogin = PortalState.LoginRequired)
        var gsb = 0
        val vm = vm(api, FakeProfiles(listOf(alice, bob), selected = "b"), onGsb = { gsb++ })
        vm.connect()
        settle()
        assertEquals(listOf("state", "login:22222222222:pwB", "state"), api.calls)
        assertEquals(Status.CONNECTED, vm.ui.value.status)
        assertEquals("Bob", vm.ui.value.profileAlias)
        assertNull(vm.ui.value.message)
        assertEquals(0, gsb)
    }

    @Test fun noProfilePromptsAdd() = runTest {
        val api = FakePortal()
        val vm = vm(api, FakeProfiles())
        vm.connect()
        settle()
        assertEquals(R.string.msg_add_profile_first, vm.ui.value.message)
        assertTrue(api.calls.isEmpty())
    }

    @Test fun siteChanged() = runTest {
        val vm = vm(FakePortal(state = PortalState.Unknown("html")), checkOnStart = true)
        settle()
        assertEquals(Status.SITE_CHANGED, vm.ui.value.status)
        assertEquals(R.string.msg_site_changed, vm.ui.value.message)
    }

    @Test fun refreshRespectsFiveMinutes() = runTest {
        val cache = StateCache(MemoryDataStore())
        cache.save(loggedIn, now - 2 * 60_000)
        val api = FakePortal(state = loggedIn)
        val vm = vm(api, cache = cache)
        vm.refresh()
        settle()
        assertTrue(api.calls.isEmpty())
        vm.refresh(force = true)
        settle()
        assertEquals(listOf("state"), api.calls)
    }

    @Test fun staleCacheIsRefreshed() = runTest {
        val cache = StateCache(MemoryDataStore())
        cache.save(loggedIn, now - 6 * 60_000)
        val api = FakePortal(state = loggedIn)
        val vm = vm(api, cache = cache)
        vm.refresh()
        settle()
        assertEquals(listOf("state"), api.calls)
        assertEquals(now, cache.last().first()?.second)
    }

    @Test fun freshCacheStartUsesProbeOnly() = runTest {
        val cache = StateCache(MemoryDataStore())
        cache.save(loggedIn, now - 60_000)
        val api = FakePortal(state = loggedIn)
        val vm = vm(api, cache = cache, checkOnStart = true, probe = { Probe.Online })
        settle()
        vm.refresh() // the ON_START refresh that follows a cold start
        settle()
        assertTrue(api.calls.isEmpty())
        assertEquals(Status.CONNECTED, vm.ui.value.status)
        assertEquals(listOf(quota), vm.ui.value.quotas)
        assertFalse(vm.ui.value.busy)
    }

    @Test fun freshCacheStartMapsOtherProbeResults() = runTest {
        suspend fun statusFor(p: Probe): HomeUiState {
            val cache = StateCache(MemoryDataStore())
            cache.save(loggedIn, now - 60_000)
            val vm = vm(FakePortal(), cache = cache, checkOnStart = true, probe = { p })
            settle()
            return vm.ui.value
        }
        assertEquals(Status.LOGIN_REQUIRED, statusFor(Probe.CaptivePortal).status)
        val off = statusFor(Probe.NoWifi)
        assertEquals(Status.NOT_ON_GSB, off.status)
        assertNull(off.message) // passive: strip only, no error banner
    }

    @Test fun staleCacheStartMakesExactlyOneStateCall() = runTest {
        val cache = StateCache(MemoryDataStore())
        cache.save(loggedIn, now - 6 * 60_000)
        val api = FakePortal(state = loggedIn, delayMs = 1_000)
        val vm = vm(api, cache = cache, checkOnStart = true, probe = { error("probe must not run") })
        runCurrent()
        vm.refresh() // ON_START racing the start check
        settle()
        vm.refresh() // cache is now fresh
        settle()
        assertEquals(listOf("state"), api.calls)
        assertEquals(Status.CONNECTED, vm.ui.value.status)
        assertFalse(vm.ui.value.busy)
    }

    @Test fun emptyCacheStartAsksPortalOnce() = runTest {
        val api = FakePortal(state = PortalState.LoginRequired)
        val vm = vm(api, checkOnStart = true)
        settle()
        assertEquals(listOf("state"), api.calls)
        assertEquals(Status.LOGIN_REQUIRED, vm.ui.value.status)
        assertTrue(vm.ui.value.cacheLoaded)
        assertFalse(vm.ui.value.busy)
    }

    @Test fun userActionTakesOverSlowStartProbe() = runTest {
        val cache = StateCache(MemoryDataStore())
        cache.save(loggedIn, now - 60_000)
        val api = FakePortal(state = loggedIn, preLogin = PortalState.LoginRequired)
        val vm = vm(api, cache = cache, checkOnStart = true, probe = { delay(10_000); Probe.Online })
        runCurrent()
        vm.connect()
        settle()
        assertEquals(listOf("state", "login:11111111111:pwA", "state"), api.calls)
        assertEquals(Status.CONNECTED, vm.ui.value.status)
        assertFalse(vm.ui.value.busy)
    }

    @Test fun unreachablePortalKeepsCachedQuotas() = runTest {
        val cache = StateCache(MemoryDataStore())
        cache.save(loggedIn, now - 6 * 60_000)
        val vm = vm(FakePortal(state = PortalState.Unreachable("timeout")), cache = cache, checkOnStart = true)
        settle()
        assertEquals(Status.UNREACHABLE, vm.ui.value.status)
        assertEquals(listOf(quota), vm.ui.value.quotas)
        assertNull(vm.ui.value.message) // passive check: no banner
    }

    @Test fun unreachableAfterUserActionShowsMessageNotSiteChanged() = runTest {
        val api = FakePortal(state = PortalState.Unreachable("timeout"))
        val vm = vm(api)
        vm.connect()
        settle()
        assertEquals(Status.UNREACHABLE, vm.ui.value.status)
        assertEquals(R.string.msg_unreachable, vm.ui.value.message)
    }

    @Test fun passiveRefreshKeepsMessageAndBusyUntouched() = runTest {
        val cache = StateCache(MemoryDataStore())
        cache.save(loggedIn, now - 60_000)
        val api = FakePortal(login = LoginResult.WrongCredentials("x"))
        val vm = vm(api, cache = cache)
        vm.connect()
        settle()
        assertEquals(R.string.msg_wrong_password, vm.ui.value.message)
        vm.refresh() // throttled
        settle()
        assertEquals(R.string.msg_wrong_password, vm.ui.value.message)
        assertFalse(vm.ui.value.busy)
    }

    @Test fun passiveNotOnGsbShowsNoBanner() = runTest {
        val vm = vm(portal = null)
        vm.refresh(force = true)
        settle()
        assertEquals(Status.NOT_ON_GSB, vm.ui.value.status)
        assertNull(vm.ui.value.message)
    }

    @Test fun unexpectedFailureBecomesMessageNotCrash() = runTest {
        val api = FakePortal(state = loggedIn).also { it.stateFails = true }
        val vm = vm(api)
        vm.connect()
        settle()
        assertEquals(R.string.msg_connect_failed, vm.ui.value.message)
        assertFalse(vm.ui.value.busy)
    }

    @Test fun failingProfileSelectionBecomesMessage() = runTest {
        val src = FakeProfiles(listOf(alice, bob)).also { it.selectFails = true }
        val vm = vm(FakePortal(), src)
        vm.selectProfile("b")
        settle()
        assertEquals(R.string.msg_connect_failed, vm.ui.value.message)
    }

    @Test fun wrongPasswordIsReportedAndFlagged() = runTest {
        val api = FakePortal(login = LoginResult.WrongCredentials("x"))
        val vm = vm(api)
        vm.connect()
        settle()
        assertEquals(R.string.msg_wrong_password, vm.ui.value.message)
        assertEquals("a", vm.ui.value.wrongCredentialsProfileId)
        assertEquals(listOf("state", "login:11111111111:pwA"), api.calls) // no state() after a failed login
    }

    @Test fun wrongPasswordSetsTheLockAndSuccessLiftsIt() = runTest {
        val api = FakePortal(login = LoginResult.WrongCredentials("x"), state = loggedIn, preLogin = PortalState.LoginRequired)
        val locked = mutableListOf<String>()
        val lifted = mutableListOf<String>()
        val vm = vm(api, onWrongCredentials = { locked += it }, onLoginSucceeded = { lifted += it })
        vm.connect(); settle()
        assertEquals(listOf("a"), locked)
        assertTrue(lifted.isEmpty())
        api.login = LoginResult.Success
        vm.connect(); settle()
        assertEquals(listOf("a"), lifted)
        assertEquals(listOf("a"), locked)
    }

    @Test fun failingLockStoreDoesNotBreakTheLogin() = runTest {
        val vm = vm(FakePortal(state = loggedIn), onLoginSucceeded = { error("disk") })
        vm.connect(); settle()
        assertEquals(Status.CONNECTED, vm.ui.value.status)
        assertNull(vm.ui.value.message)
    }

    @Test fun disconnectPausesAutoReconnectAndDoesNotConfirmGsb() = runTest {
        val api = FakePortal(state = PortalState.LoginRequired)
        var pauses = 0
        var gsb = 0
        val order = mutableListOf<String>()
        val vm = vm(
            api, onGsb = { gsb++ },
            onUserDisconnect = { pauses++; order += "pause:" + api.calls.joinToString() },
        )
        vm.disconnect(); settle()
        assertEquals(1, pauses)
        assertEquals(0, gsb) // Kes is not "the app is in use on GSB": it must not (re)start the service
        assertEquals(listOf("pause:"), order) // paused before the first portal request
        assertEquals(listOf("logout", "state"), api.calls)
    }

    @Test fun connectTellsTheServiceOnlyAfterTheLoginSucceeded() = runTest {
        val api = FakePortal(state = loggedIn, preLogin = PortalState.LoginRequired)
        var gsb = 0
        val seenCalls = mutableListOf<List<String>>()
        val vm = vm(api, onGsb = { gsb++ }, onLoginSucceeded = { seenCalls += api.calls.toList() })
        vm.connect(); settle()
        assertEquals(0, gsb)
        assertEquals(listOf(listOf("state", "login:11111111111:pwA")), seenCalls) // after the login, before nothing else
    }

    @Test fun wrongPasswordConnectNeverTellsTheService() = runTest {
        var gsb = 0
        var ok = 0
        val vm = vm(FakePortal(login = LoginResult.WrongCredentials("x")), onGsb = { gsb++ }, onLoginSucceeded = { ok++ })
        vm.connect(); settle()
        assertEquals(0, gsb)
        assertEquals(0, ok)
    }

    @Test fun passiveRefreshesReportGsbSeenButKesDoesNot() = runTest {
        val api = FakePortal(state = loggedIn)
        var gsb = 0
        val vm = vm(api, onGsb = { gsb++ })
        vm.refresh(force = true); settle()
        assertEquals(1, gsb)
        vm.disconnect(); settle()
        assertEquals(1, gsb)
    }

    @Test fun afterKesPassiveRefreshesDoNotStartTheServiceButConnectDoes() = runTest {
        // Real trigger wired the way MainActivity does it.
        var starts = 0
        val trigger = io.github.yyusufak.yurtnet.service.ReconnectTrigger(
            { true }, { starts++ }, {}, kotlinx.coroutines.CoroutineScope(StandardTestDispatcher(testScheduler)),
        )
        val changed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val vm = vm(
            FakePortal(state = loggedIn), onGsb = { trigger.onGsbSeen() },
            onUserDisconnect = { trigger.onUserDisconnect() }, onLoginSucceeded = { trigger.onUserConnect() },
            portalChanged = changed,
        )
        vm.disconnect(); settle()
        vm.refresh(force = true); settle()
        changed.tryEmit(Unit); settle() // e.g. a profile was removed elsewhere
        assertEquals(0, starts)
        vm.connect(); settle()
        assertEquals(1, starts)
    }

    @Test fun rejectedAndErrorAreReported() = runTest {
        val api = FakePortal(login = LoginResult.Rejected("Kota doldu"))
        val vm = vm(api)
        vm.connect()
        settle()
        assertEquals(R.string.msg_login_rejected, vm.ui.value.message)
        assertEquals("Kota doldu", vm.ui.value.messageDetail)
        api.login = LoginResult.Error(RuntimeException())
        vm.connect()
        settle()
        assertEquals(R.string.msg_connect_failed, vm.ui.value.message)
        assertNull(vm.ui.value.messageDetail)
    }

    @Test fun disconnectLogsOutThenRechecks() = runTest {
        val api = FakePortal(state = PortalState.LoginRequired)
        val vm = vm(api)
        vm.disconnect()
        settle()
        assertEquals(listOf("logout", "state"), api.calls)
        assertEquals(Status.LOGIN_REQUIRED, vm.ui.value.status)
        // With mobile data on, Android moves to it at once: say so, or Kes looks like it did nothing.
        assertEquals(R.string.msg_disconnected_mobile_note, vm.ui.value.message)
    }

    @Test fun disconnectThatStillReadsLoggedInGetsNoNote() = runTest {
        val vm = vm(FakePortal(state = loggedIn))
        vm.disconnect(); settle()
        assertEquals(Status.CONNECTED, vm.ui.value.status)
        assertNull(vm.ui.value.message)
    }

    @Test fun wifiGoneShowsNotOnGsbWithoutPortalWork() = runTest {
        val api = FakePortal(state = PortalState.LoginRequired)
        val states = mutableListOf<io.github.yyusufak.yurtnet.net.ConnState>()
        val vm = vm(api, onConnState = { states += it })
        vm.disconnect(); settle()
        assertEquals(Status.LOGIN_REQUIRED, vm.ui.value.status)
        api.calls.clear()
        vm.onWifiGone(); settle()
        assertEquals(Status.NOT_ON_GSB, vm.ui.value.status)
        assertEquals(io.github.yyusufak.yurtnet.net.ConnState.NOT_ON_GSB, states.last())
        assertEquals(emptyList<String>(), api.calls)
    }

    @Test fun wifiPresenceOnReturnReconcilesAStaleStatus() = runTest {
        val api = FakePortal(state = PortalState.LoginRequired)
        val vm = vm(api)
        vm.disconnect(); settle()
        assertEquals(Status.LOGIN_REQUIRED, vm.ui.value.status)
        api.calls.clear()
        vm.onWifiPresence(true); settle() // still on Wi-Fi: nothing to fix, no portal work
        assertEquals(Status.LOGIN_REQUIRED, vm.ui.value.status)
        assertEquals(emptyList<String>(), api.calls)
        vm.onWifiPresence(false); settle() // Wi-Fi was turned off while away
        assertEquals(Status.NOT_ON_GSB, vm.ui.value.status)
        api.state = loggedIn
        vm.onWifiPresence(true); settle() // and back on (logged in elsewhere meanwhile)
        assertEquals(Status.CONNECTED, vm.ui.value.status)
    }

    @Test fun theKesNoteGoesAwayWhenWifiChanges() = runTest {
        val api = FakePortal(state = PortalState.LoginRequired)
        val vm = vm(api)
        vm.disconnect(); settle()
        assertEquals(R.string.msg_disconnected_mobile_note, vm.ui.value.message)
        vm.onWifiGone(); settle()
        assertNull(vm.ui.value.message)
        vm.disconnect(); settle()
        assertEquals(R.string.msg_disconnected_mobile_note, vm.ui.value.message)
        vm.onWifiJoined(); settle()
        assertNull(vm.ui.value.message)
    }

    @Test fun wifiJoinedRechecks() = runTest {
        val api = FakePortal(state = loggedIn)
        val vm = vm(api)
        vm.onWifiGone(); settle()
        assertEquals(Status.NOT_ON_GSB, vm.ui.value.status)
        vm.onWifiJoined(); settle()
        assertEquals(Status.CONNECTED, vm.ui.value.status)
    }

    @Test fun connectAndDisconnectAnnounceSessionChange() = runTest {
        var changes = 0
        val vm = vm(FakePortal(state = loggedIn), onSessionChanged = { changes++ })
        vm.connect(); settle()
        assertEquals(1, changes)
        vm.disconnect(); settle()
        assertEquals(2, changes)
    }

    @Test fun failedDisconnectShowsError() = runTest {
        val api = FakePortal(logoutOk = false)
        val vm = vm(api)
        vm.disconnect()
        settle()
        assertEquals(listOf("logout"), api.calls)
        assertEquals(R.string.msg_disconnect_failed, vm.ui.value.message)
    }

    @Test fun secondTapWhileBusyIsIgnored() = runTest {
        val api = FakePortal(state = loggedIn, delayMs = 1_000, preLogin = PortalState.LoginRequired)
        val vm = vm(api)
        vm.connect()
        vm.connect()
        settle()
        assertEquals(1, api.calls.count { it.startsWith("login") })
    }

    @Test fun exposesProfilesAndLoadFailure() = runTest {
        val src = FakeProfiles(listOf(alice, bob), failed = true)
        val vm = vm(FakePortal(), src)
        runCurrent()
        assertEquals(listOf(ProfileChoice("a", "Ali"), ProfileChoice("b", "Bob")), vm.ui.value.profiles)
        assertEquals("a", vm.ui.value.selectedProfileId)
        assertTrue(vm.ui.value.profilesLoadFailed)
        vm.selectProfile("b")
        settle()
        assertEquals("Bob", vm.ui.value.profileAlias)
    }

    @Test fun changingSelectedProfileDropsPreviousQuota() = runTest {
        val cache = StateCache(MemoryDataStore())
        cache.save(loggedIn, now - 60_000)
        val src = FakeProfiles(listOf(alice, bob))
        val vm = vm(FakePortal(), src, cache = cache)
        settle()
        assertEquals(listOf(quota), vm.ui.value.quotas) // the cache belongs to the selected profile
        src.selectedId.value = "b"
        settle()
        assertTrue(vm.ui.value.quotas.isEmpty())
        assertNull(vm.ui.value.updatedAtMs)
        assertNull(cache.last().first()) // a restart must not bring the old profile's quota back
    }

    @Test fun firstProfileLoadKeepsCachedQuota() = runTest {
        val cache = StateCache(MemoryDataStore())
        cache.save(loggedIn, now - 60_000)
        val vm = vm(FakePortal(), FakeProfiles(listOf(alice)), cache = cache)
        settle()
        assertEquals(listOf(quota), vm.ui.value.quotas)
        assertEquals(loggedIn, cache.last().first()?.first)
    }

    @Test fun failedProfileSelectionResultBecomesMessage() = runTest {
        val src = object : ProfileSource by FakeProfiles(listOf(alice, bob)) {
            override suspend fun select(id: String) = false
        }
        val vm = vm(FakePortal(), src)
        vm.selectProfile("b")
        settle()
        assertEquals(R.string.msg_profile_action_failed, vm.ui.value.message)
        assertEquals("a", src.selectedId.value)
    }

    @Test fun chipSwitchLogsOutThenLogsInWithTheNewProfile() = runTest {
        val api = FakePortal(state = loggedIn)
        val src = FakeProfiles(listOf(alice, bob))
        val succeeded = mutableListOf<String>()
        val cache = StateCache(MemoryDataStore())
        val savedFor = mutableListOf<String?>()
        backgroundScope.launch { cache.saved.collect { savedFor += it.profileId } }
        runCurrent()
        val vm = vm(api, src, cache = cache, onLoginSucceeded = { succeeded += it })
        settle()
        vm.selectProfile("b")
        settle()
        assertEquals(listOf("state", "logout", "login:22222222222:pwB", "state"), api.calls)
        assertEquals("b", src.selectedId.value)
        assertEquals(listOf("b"), succeeded)
        assertEquals(Status.CONNECTED, vm.ui.value.status)
        assertEquals(listOf("b"), savedFor) // the quota belongs to the account that is logged in now
        assertEquals(listOf(quota), vm.ui.value.quotas) // and the observer did not drop it a second time
        assertEquals(listOf(quota), cache.last().first()?.first?.quotas)
        assertFalse(vm.ui.value.busy)
    }

    @Test fun chipSwitchDoesNothingWhenTheOldSessionCannotBeEnded() = runTest {
        val api = FakePortal(state = loggedIn, logoutOk = false)
        val src = FakeProfiles(listOf(alice, bob))
        val vm = vm(api, src)
        settle()
        vm.selectProfile("b")
        settle()
        assertEquals(listOf("state", "logout"), api.calls) // no login with the new account
        assertEquals("a", src.selectedId.value)
        assertEquals(R.string.msg_logout_failed, vm.ui.value.message)
    }

    @Test fun chipSwitchOnTheSelectedProfileSendsNothing() = runTest {
        val api = FakePortal(state = loggedIn)
        val vm = vm(api, FakeProfiles(listOf(alice, bob)))
        settle()
        vm.selectProfile("a")
        settle()
        assertTrue(api.calls.isEmpty())
    }

    @Test fun chipSwitchOffTheDormWifiOnlySelects() = runTest {
        val src = FakeProfiles(listOf(alice, bob))
        val vm = vm(null, src)
        settle()
        vm.selectProfile("b")
        settle()
        assertEquals("b", src.selectedId.value)
        assertEquals(R.string.msg_switched_not_on_gsb, vm.ui.value.message)
    }

    @Test fun chipSwitchWithAWrongPasswordLocksTheNewProfile() = runTest {
        val api = FakePortal(state = loggedIn, login = LoginResult.WrongCredentials("x"))
        val locked = mutableListOf<String>()
        val vm = vm(api, FakeProfiles(listOf(alice, bob)), onWrongCredentials = { locked += it })
        settle()
        vm.selectProfile("b")
        settle()
        assertEquals(listOf("b"), locked)
        assertEquals("b", vm.ui.value.wrongCredentialsProfileId)
        assertEquals(R.string.msg_wrong_password, vm.ui.value.message)
    }

    @Test fun chipSwitchIntoTheDeviceLimitOffersTheTakeOver() = runTest {
        val limit = LoginResult.DeviceLimit(listOf(ActiveSession("13-12-2026 01:06:24", "02-00-00-00-00-01")))
        val api = FakePortal(state = loggedIn, login = limit)
        val vm = vm(api, FakeProfiles(listOf(alice, bob)))
        settle()
        vm.selectProfile("b")
        settle()
        assertEquals(Status.DEVICE_LIMIT, vm.ui.value.status)
        assertEquals(limit.sessions, vm.ui.value.deviceLimit)
    }

    @Test fun aRefusedLoginBlocksAutomaticLoginsForThatProfile() = runTest {
        val refused = mutableListOf<String>()
        val vm = vm(FakePortal(login = LoginResult.Rejected("Hesabınız kilitlendi.")), onLoginRefused = { refused += it })
        vm.connect()
        settle()
        assertEquals(listOf("a"), refused)
        assertEquals(R.string.msg_login_rejected, vm.ui.value.message)
    }

    @Test fun passiveRefreshSkipsWhileGateIsTaken() = runTest {
        val gate = PortalGate()
        val api = FakePortal(state = loggedIn)
        val vm = vm(api, gate = gate)
        val holder = launch { gate.withPortal { delay(10_000) } }
        runCurrent()
        vm.refresh() // empty cache: would fetch
        runCurrent()
        assertTrue(api.calls.isEmpty())
        assertFalse(vm.ui.value.busy)
        holder.join()
        vm.refresh()
        settle()
        assertEquals(listOf("state"), api.calls)
    }

    @Test fun userActionWaitsForGateInsteadOfDropping() = runTest {
        val gate = PortalGate()
        val api = FakePortal(state = loggedIn, preLogin = PortalState.LoginRequired)
        val vm = vm(api, gate = gate)
        val holder = launch { gate.withPortal { delay(10_000) } }
        runCurrent()
        vm.connect()
        runCurrent()
        assertTrue(vm.ui.value.busy) // shown as busy while it waits
        assertTrue(api.calls.isEmpty())
        holder.join()
        settle()
        assertEquals(listOf("state", "login:11111111111:pwA", "state"), api.calls)
        assertFalse(vm.ui.value.busy)
    }

    @Test fun portalChangedSignalRereadsState() = runTest {
        val signal = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val api = FakePortal(state = loggedIn)
        val vm = vm(api, portalChanged = signal)
        runCurrent()
        signal.tryEmit(Unit)
        settle()
        assertEquals(listOf("state"), api.calls)
        assertEquals(Status.CONNECTED, vm.ui.value.status)
    }

    // ---- device limit ----

    private val session = ActiveSession("13-12-2026 01:06:24", "02-00-00-00-00-01")

    @Test fun connectOnADeviceLimitOffersEndingTheListedSessionButNeverDoesIt() = runTest {
        val api = FakePortal(login = LoginResult.DeviceLimit(listOf(session)))
        var wrong = 0
        var succeeded = 0
        val vm = vm(api, onWrongCredentials = { wrong++ }, onLoginSucceeded = { succeeded++ })
        vm.connect()
        settle()
        assertEquals(Status.DEVICE_LIMIT, vm.ui.value.status)
        assertEquals(listOf(session), vm.ui.value.deviceLimit)
        assertNull(vm.ui.value.wrongCredentialsProfileId)
        assertEquals(0, wrong) // not a password problem: nothing is locked
        assertEquals(0, succeeded)
        assertEquals(listOf("state", "login:11111111111:pwA"), api.calls) // nothing is ended
    }

    @Test fun takeOverPassesTheConfirmedSessionAndClearsTheOfferOnSuccess() = runTest {
        val api = FakePortal(state = loggedIn, preLogin = PortalState.LoginRequired)
        var succeeded = 0
        val vm = vm(api, onLoginSucceeded = { succeeded++ })
        vm.takeOver(session)
        settle()
        assertEquals(listOf("takeOver:11111111111:pwA", "state"), api.calls)
        assertEquals(listOf("02-00-00-00-00-01"), api.confirmedMacs)
        assertEquals(Status.CONNECTED, vm.ui.value.status)
        assertNull(vm.ui.value.deviceLimit)
        assertNull(vm.ui.value.message)
        assertEquals(1, succeeded)
        assertFalse(vm.ui.value.busy)
    }

    @Test fun takeOverThatStillSeesTheLimitSaysSoAndKeepsTheOffer() = runTest {
        val api = FakePortal().apply { takeOverAnswer = TakeOverResult.Done(LoginResult.DeviceLimit(listOf(session))) }
        val vm = vm(api)
        vm.takeOver(session)
        settle()
        assertEquals(R.string.msg_end_other_still_open, vm.ui.value.message)
        assertEquals(Status.DEVICE_LIMIT, vm.ui.value.status)
        assertEquals(listOf(session), vm.ui.value.deviceLimit)
        assertFalse(vm.ui.value.busy)
    }

    @Test fun takeOverWhoseListChangedShowsTheFreshListAndEndsNothing() = runTest {
        val other = ActiveSession("13-12-2026 02:00:00", "02-00-00-00-00-99")
        val api = FakePortal().apply { takeOverAnswer = TakeOverResult.ListChanged(listOf(other)) }
        val vm = vm(api)
        vm.takeOver(session)
        settle()
        assertEquals(R.string.msg_end_other_list_changed, vm.ui.value.message)
        assertEquals(listOf(other), vm.ui.value.deviceLimit) // the card now names the new row
        assertEquals(Status.DEVICE_LIMIT, vm.ui.value.status)
    }

    @Test fun takeOverThatCouldNotEndTheSessionReportsIt() = runTest {
        val api = FakePortal().apply { takeOverAnswer = TakeOverResult.EndFailed }
        val vm = vm(api)
        vm.takeOver(session)
        settle()
        assertEquals(R.string.msg_end_other_failed, vm.ui.value.message)
        assertFalse(vm.ui.value.busy)
    }

    @Test fun takeOverWhoseLoginFailedAfterwardsIsAConnectFailure() = runTest {
        val api = FakePortal().apply { takeOverAnswer = TakeOverResult.Done(LoginResult.Error(RuntimeException("hop"))) }
        val vm = vm(api)
        vm.takeOver(session)
        settle()
        assertEquals(R.string.msg_connect_failed, vm.ui.value.message)
    }

    @Test fun takeOverWithAWrongPasswordLocksTheProfile() = runTest {
        val api = FakePortal().apply { takeOverAnswer = TakeOverResult.Done(LoginResult.WrongCredentials("x")) }
        val locked = mutableListOf<String>()
        val vm = vm(api, onWrongCredentials = { locked += it })
        vm.takeOver(session)
        settle()
        assertEquals(listOf("a"), locked)
        assertEquals(R.string.msg_wrong_password, vm.ui.value.message)
    }

    @Test fun takeOverNeedsAProfileAndANetwork() = runTest {
        val none = FakePortal()
        val noProfile = vm(none, FakeProfiles())
        noProfile.takeOver(session)
        settle()
        assertEquals(R.string.msg_add_profile_first, noProfile.ui.value.message)
        assertTrue(none.calls.isEmpty())

        val offWifi = vm(null)
        offWifi.takeOver(session)
        settle()
        assertEquals(R.string.msg_not_on_gsb, offWifi.ui.value.message)
    }

    @Test fun nothingButTakeOverEverEndsTheOtherSession() = runTest {
        val api = FakePortal(login = LoginResult.DeviceLimit(listOf(session)))
        val vm = vm(api, checkOnStart = true)
        settle()
        vm.refresh(force = true); settle()
        vm.connect(); settle()
        vm.disconnect(); settle()
        assertFalse(api.calls.toString(), api.calls.any { it.startsWith("takeOver") })
    }

    @Test fun aPassiveReadOfLoginRequiredKeepsTheOfferCard() = runTest {
        val api = FakePortal(login = LoginResult.DeviceLimit(listOf(session)))
        val vm = vm(api)
        vm.connect(); settle()
        assertEquals(listOf(session), vm.ui.value.deviceLimit)
        vm.refresh(force = true); settle() // state() says LoginRequired (a fresh session sees no limit page)
        assertEquals(listOf(session), vm.ui.value.deviceLimit)
        assertEquals(Status.LOGIN_REQUIRED, vm.ui.value.status) // the strip tells what this read found; the card stays
        api.state = loggedIn
        vm.refresh(force = true); settle()
        assertNull(vm.ui.value.deviceLimit) // once online the offer is gone
    }

    @Test fun connectWhenAlreadyLoggedInSendsNoLoginAtAll() = runTest {
        val api = FakePortal(state = loggedIn)
        var succeeded = 0
        val vm = vm(api, onLoginSucceeded = { succeeded++ })
        vm.connect()
        settle()
        assertEquals(listOf("state"), api.calls)
        assertEquals(Status.CONNECTED, vm.ui.value.status)
        assertEquals(listOf(quota), vm.ui.value.quotas)
        assertEquals(1, succeeded) // the user acted: lock lifted, auto-reconnect on
        assertNull(vm.ui.value.message)
    }




    @Test fun portalReadsFeedTheAppWideConnectionState() = runTest {
        val seen = mutableListOf<io.github.yyusufak.yurtnet.net.ConnState>()
        val api = FakePortal(state = loggedIn)
        val vm = vm(api, onConnState = { seen += it })
        vm.refresh(force = true); settle()
        api.state = PortalState.LoginRequired
        vm.refresh(force = true); settle()
        api.state = PortalState.Unreachable("x") // says nothing
        vm.refresh(force = true); settle()
        val off = vm(null, onConnState = { seen += it })
        off.refresh(force = true); settle()
        assertEquals(
            listOf(
                io.github.yyusufak.yurtnet.net.ConnState.CONNECTED,
                io.github.yyusufak.yurtnet.net.ConnState.LOGIN_REQUIRED,
                io.github.yyusufak.yurtnet.net.ConnState.NOT_ON_GSB,
            ),
            seen,
        )
    }

    @Test fun theOfferIsDroppedWhenTheProfileChangesOrWeLeaveTheDormNetwork() = runTest {
        val profiles = FakeProfiles(listOf(alice, bob))
        var onWifi = true
        val api = FakePortal(login = LoginResult.DeviceLimit(listOf(session)))
        val vm = HomeViewModel(
            portal = { if (onWifi) api else null },
            profiles = { profiles },
            cache = StateCache(MemoryDataStore()),
            clock = { now },
            checkOnStart = false,
        )
        vm.connect(); settle()
        assertEquals(listOf(session), vm.ui.value.deviceLimit)

        profiles.selectedId.value = "b" // another account: the offer names the old one's session
        settle()
        assertNull(vm.ui.value.deviceLimit)

        vm.connect(); settle()
        assertEquals(listOf(session), vm.ui.value.deviceLimit)
        onWifi = false
        vm.refresh(force = true); settle()
        assertNull(vm.ui.value.deviceLimit)
        assertEquals(Status.NOT_ON_GSB, vm.ui.value.status)
    }

    @Test fun aConnectErrorDropsTheOffer() = runTest {
        val api = FakePortal(login = LoginResult.DeviceLimit(listOf(session)))
        val vm = vm(api)
        vm.connect(); settle()
        assertEquals(listOf(session), vm.ui.value.deviceLimit)
        api.login = LoginResult.Error(RuntimeException("x"))
        vm.connect(); settle()
        assertNull(vm.ui.value.deviceLimit)
    }
}
