package io.github.yyusufak.yurtnet.ui.home

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.ActivityPage
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.PackageType
import io.github.yyusufak.yurtnet.core.PortalApi
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.core.QuotaPackage
import io.github.yyusufak.yurtnet.data.Profile
import io.github.yyusufak.yurtnet.data.ProfileSource
import io.github.yyusufak.yurtnet.data.StateCache
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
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
        override suspend fun select(id: String) {
            selectedId.value = id
        }
    }

    private class FakePortal(
        var state: PortalState = PortalState.LoginRequired,
        var login: LoginResult = LoginResult.Success,
        var logoutOk: Boolean = true,
        private val delayMs: Long = 0,
    ) : PortalApi {
        val calls = mutableListOf<String>()
        override suspend fun state(): PortalState {
            calls += "state"
            if (delayMs > 0) delay(delayMs)
            return state
        }

        override suspend fun login(tc: String, password: String): LoginResult {
            calls += "login:$tc:$password"
            return login
        }

        override suspend fun logout(): Boolean {
            calls += "logout"
            return logoutOk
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
    ) = HomeViewModel(
        portal = { providerCalls?.add(Unit); portal },
        profiles = { profiles },
        cache = cache,
        clock = { now },
        onGsbConfirmed = onGsb,
        checkOnStart = checkOnStart,
    )

    private fun TestScope.settle() = advanceUntilIdle()

    @Test fun showsCacheImmediately() = runTest {
        val cache = StateCache(MemoryDataStore())
        cache.save(loggedIn, now - 60_000)
        val vm = vm(FakePortal(state = loggedIn, delayMs = 2_000), cache = cache, checkOnStart = true)
        runCurrent()
        // The portal is still 2 s away, yet the cached quota is already on screen.
        assertEquals(listOf(quota), vm.ui.value.quotas)
        assertEquals(now - 60_000, vm.ui.value.updatedAtMs)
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
        val api = FakePortal()
        var gsb = 0
        val vm = vm(portal = null, onGsb = { gsb++ })
        vm.connect(); vm.disconnect(); vm.refresh(force = true)
        settle()
        assertTrue(api.calls.isEmpty())
        assertEquals(0, gsb)
        assertEquals(R.string.msg_not_on_gsb, vm.ui.value.message)
    }

    @Test fun connectUsesSelectedProfile() = runTest {
        val api = FakePortal(state = loggedIn)
        var gsb = 0
        val vm = vm(api, FakeProfiles(listOf(alice, bob), selected = "b"), onGsb = { gsb++ })
        vm.connect()
        settle()
        assertEquals(listOf("login:22222222222:pwB", "state"), api.calls)
        assertEquals(Status.CONNECTED, vm.ui.value.status)
        assertEquals("Bob", vm.ui.value.profileAlias)
        assertNull(vm.ui.value.message)
        assertEquals(1, gsb)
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

    @Test fun checksPortalOnStart() = runTest {
        val vm = vm(FakePortal(state = PortalState.LoginRequired), checkOnStart = true)
        settle()
        assertEquals(Status.LOGIN_REQUIRED, vm.ui.value.status)
        assertFalse(vm.ui.value.busy)
    }

    @Test fun wrongPasswordIsReportedAndFlagged() = runTest {
        val api = FakePortal(login = LoginResult.WrongCredentials("x"))
        val vm = vm(api)
        vm.connect()
        settle()
        assertEquals(R.string.msg_wrong_password, vm.ui.value.message)
        assertEquals("a", vm.ui.value.wrongCredentialsProfileId)
        assertEquals(listOf("login:11111111111:pwA"), api.calls) // no state() after a failed login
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
        val api = FakePortal(state = loggedIn, delayMs = 1_000)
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
}
