package io.github.yyusufak.yurtnet.ui.profiles

import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.ActivityPage
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.PortalApi
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.data.Profile
import io.github.yyusufak.yurtnet.data.ProfileException
import io.github.yyusufak.yurtnet.net.PortalGate
import io.github.yyusufak.yurtnet.ui.home.HomeViewModel
import io.github.yyusufak.yurtnet.data.StateCache
import kotlinx.coroutines.launch
import io.github.yyusufak.yurtnet.data.ProfileStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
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
class ProfilesViewModelTest {

    @Before fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    /** Same selection rules as the real repository. */
    private class FakeStore(list: List<Profile> = emptyList(), selected: String? = list.firstOrNull()?.id) : ProfileStore {
        override val profiles = MutableStateFlow(list)
        override val selectedId = MutableStateFlow(selected)
        override val loadFailed = MutableStateFlow(false)
        val calls = mutableListOf<String>()
        var removeFails = false
        var selectFails = false
        var removeReturnsFalse = false
        var addDelayMs = 0L

        override suspend fun select(id: String): Boolean {
            calls += "select:$id"
            if (selectFails) return false
            selectedId.value = id
            return true
        }

        override suspend fun add(alias: String, tc: String, password: String): Result<Profile> {
            if (tc.length != 11 || !tc.all { it in '0'..'9' }) {
                return Result.failure(ProfileException.InvalidTc())
            }
            if (password.isBlank()) return Result.failure(ProfileException.BlankPassword())
            delay(addDelayMs)
            val p = Profile("id${profiles.value.size}", alias.trim(), tc, password)
            profiles.value = profiles.value + p
            if (selectedId.value == null) selectedId.value = p.id
            return Result.success(p)
        }

        var updateResult: Boolean? = null // null: behave like the real store

        override suspend fun update(id: String, alias: String, password: String): Boolean {
            calls += "update:$id:$alias:$password"
            updateResult?.let { return it }
            if (password.isBlank()) return false
            val p = profiles.value.firstOrNull { it.id == id } ?: return false
            profiles.value = profiles.value.map { if (it === p) p.copy(alias = alias.trim(), password = password) else it }
            return true
        }

        override suspend fun remove(id: String): Boolean {
            if (removeFails) error("disk")
            if (removeReturnsFalse) return false
            val list = profiles.value.filterNot { it.id == id }
            if (selectedId.value == id) selectedId.value = list.firstOrNull()?.id
            profiles.value = list
            return true
        }
    }

    private class FakePortal(
        var state: PortalState = PortalState.LoginRequired,
        var login: LoginResult = LoginResult.Success,
        var logoutOk: Boolean = true,
        private val log: MutableList<String> = mutableListOf(),
    ) : PortalApi {
        val calls get() = log
        override suspend fun state(): PortalState { log += "state"; return state }
        override suspend fun login(tc: String, password: String): LoginResult { log += "login:$tc:$password"; return login }
        override suspend fun logout(): Boolean { log += "logout"; return logoutOk }
        override suspend fun takeOver(tc: String, password: String, confirmed: io.github.yyusufak.yurtnet.core.ActiveSession): io.github.yyusufak.yurtnet.core.TakeOverResult =
            io.github.yyusufak.yurtnet.core.TakeOverResult.EndFailed
        override suspend fun activities(): ActivityPage? = null
    }

    private val alice = Profile("a", "Ali", "11111111111", "pwA")
    private val bob = Profile("b", "Bob", "22222222222", "pwB")
    private val loggedIn = PortalState.LoggedIn("Ad Soyad", emptyList())

    private fun vm(
        portal: PortalApi?,
        store: FakeStore = FakeStore(listOf(alice, bob)),
        changed: MutableList<Unit> = mutableListOf(),
        gate: PortalGate = PortalGate(),
        onWrong: suspend (String) -> Unit = {},
        onSuccess: suspend (String) -> Unit = {},
        onRemoved: suspend (String) -> Unit = {},
        onEdited: suspend (String) -> Unit = {},
        locked: kotlinx.coroutines.flow.Flow<Set<String>> = kotlinx.coroutines.flow.flowOf(emptySet()),
    ) = ProfilesViewModel(
        portal = { portal }, store = { store }, gate = gate, onPortalChanged = { changed += Unit },
        onWrongCredentials = onWrong, onLoginSucceeded = onSuccess, onProfileRemoved = onRemoved,
        onPasswordEdited = onEdited, lockedIds = locked,
    )

    private fun TestScope.settle() = advanceUntilIdle()

    @Test fun editPasswordSavesAndLiftsTheLock() = runTest {
        val store = FakeStore(listOf(alice, bob))
        val edited = mutableListOf<String>()
        val vm = vm(null, store, onEdited = { edited += it })
        settle()
        vm.update("a", " Yurt ", "yeni"); settle()
        assertEquals(Profile("a", "Yurt", "11111111111", "yeni"), store.profiles.value.first { it.id == "a" })
        assertEquals(listOf("a"), edited)
        assertNull(vm.ui.value.editError)
        assertEquals(1, vm.ui.value.editVersion)
        assertEquals("Yurt", vm.ui.value.profiles.first { it.id == "a" }.alias)
    }

    @Test fun editClearsTheWrongPasswordMarkOfThatProfile() = runTest {
        val api = FakePortal(login = LoginResult.WrongCredentials("x"))
        val vm = vm(api, FakeStore(listOf(alice, bob)))
        vm.switchTo("b"); settle()
        assertEquals("b", vm.ui.value.wrongCredentialsProfileId)
        vm.update("b", "", "düzgün"); settle()
        assertNull(vm.ui.value.wrongCredentialsProfileId)
    }

    @Test fun aliasOnlyEditKeepsPasswordAndKeepsTheLock() = runTest {
        val store = FakeStore(listOf(alice, bob))
        val edited = mutableListOf<String>()
        val vm = vm(null, store, onEdited = { edited += it })
        vm.update("a", "Yeni ad", ""); settle()
        assertEquals(Profile("a", "Yeni ad", "11111111111", "pwA"), store.profiles.value.first { it.id == "a" })
        assertTrue(edited.isEmpty())
        assertEquals(1, vm.ui.value.editVersion)
    }

    @Test fun blankAliasKeepsTheCurrentAlias() = runTest {
        val store = FakeStore(listOf(alice, bob))
        val vm = vm(null, store)
        vm.update("a", "  ", "yeni"); settle()
        assertEquals("Ali", store.profiles.value.first { it.id == "a" }.alias)
    }

    @Test fun failedEditShowsErrorAndKeepsTheLock() = runTest {
        val store = FakeStore(listOf(alice, bob)).also { it.updateResult = false }
        val edited = mutableListOf<String>()
        val vm = vm(null, store, onEdited = { edited += it })
        vm.update("a", "x", "yeni"); settle()
        assertEquals(R.string.msg_profile_save_failed, vm.ui.value.editError)
        assertEquals(0, vm.ui.value.editVersion)
        assertTrue(edited.isEmpty())
        vm.clearEditError()
        assertNull(vm.ui.value.editError)
    }

    @Test fun editOfUnknownProfileFails() = runTest {
        val vm = vm(null)
        vm.update("zzz", "x", "y"); settle()
        assertEquals(R.string.msg_profile_action_failed, vm.ui.value.editError)
    }

    @Test fun lockFailureDoesNotBreakAnEditThatWasSaved() = runTest {
        val vm = vm(null, onEdited = { error("datastore") })
        vm.update("a", "x", "yeni"); settle()
        assertNull(vm.ui.value.editError)
        assertEquals(1, vm.ui.value.editVersion)
    }

    @Test fun lockedIdsReachTheState() = runTest {
        val locked = MutableStateFlow(emptySet<String>())
        val vm = vm(null, locked = locked)
        settle()
        assertTrue(vm.ui.value.lockedIds.isEmpty())
        locked.value = setOf("b")
        settle()
        assertEquals(setOf("b"), vm.ui.value.lockedIds)
        locked.value = emptySet()
        settle()
        assertTrue(vm.ui.value.lockedIds.isEmpty())
    }

    @Test fun switchLogsOutThenIn() = runTest {
        val log = mutableListOf<String>()
        val api = FakePortal(state = loggedIn, log = log)
        val store = FakeStore(listOf(alice, bob))
        val changed = mutableListOf<Unit>()
        val vm = vm(api, store, changed)
        vm.switchTo("b"); settle()
        assertEquals(listOf("state", "logout", "login:22222222222:pwB"), log)
        assertEquals(listOf("select:b"), store.calls)
        assertEquals("b", vm.ui.value.selectedId)
        assertNull(vm.ui.value.message)
        assertFalse(vm.ui.value.busy)
        assertEquals(1, changed.size)
    }

    @Test fun switchAbortsWhenLogoutFails() = runTest {
        val api = FakePortal(state = loggedIn, logoutOk = false)
        val store = FakeStore(listOf(alice, bob))
        val changed = mutableListOf<Unit>()
        val vm = vm(api, store, changed)
        vm.switchTo("b"); settle()
        assertEquals(listOf("state", "logout"), api.calls)
        assertEquals(R.string.msg_logout_failed, vm.ui.value.message)
        assertEquals("a", vm.ui.value.selectedId) // the old profile stays selected
        assertTrue(store.calls.isEmpty())
        assertTrue(changed.isEmpty())
        assertFalse(vm.ui.value.busy)
    }

    @Test fun switchWhenLoggedOutSelectsThenLogsIn() = runTest {
        val api = FakePortal(state = PortalState.LoginRequired)
        val vm = vm(api)
        vm.switchTo("b"); settle()
        assertEquals(listOf("state", "login:22222222222:pwB"), api.calls)
        assertEquals("b", vm.ui.value.selectedId)
    }

    @Test fun switchOffGsbOnlySelects() = runTest {
        var asked = 0
        val api = FakePortal(state = loggedIn)
        val store = FakeStore(listOf(alice, bob))
        val vm = ProfilesViewModel(portal = { asked++; null }, store = { store })
        vm.switchTo("b"); settle()
        assertEquals(1, asked)
        assertTrue(api.calls.isEmpty())
        assertEquals("b", vm.ui.value.selectedId)
        assertEquals(R.string.msg_switched_not_on_gsb, vm.ui.value.message)
    }

    @Test fun wrongPasswordOnSwitchIsReportedAndFlagged() = runTest {
        val api = FakePortal(state = loggedIn, login = LoginResult.WrongCredentials("x"))
        val changed = mutableListOf<Unit>()
        val vm = vm(api, changed = changed)
        vm.switchTo("b"); settle()
        assertEquals(listOf("state", "logout", "login:22222222222:pwB"), api.calls)
        assertEquals(R.string.msg_wrong_password, vm.ui.value.message)
        assertEquals("b", vm.ui.value.wrongCredentialsProfileId)
        assertEquals(1, changed.size) // we are logged out now; home must re-read
    }

    @Test fun switchSetsAndLiftsTheLock() = runTest {
        val api = FakePortal(state = loggedIn, login = LoginResult.WrongCredentials("x"))
        val locked = mutableListOf<String>()
        val lifted = mutableListOf<String>()
        val vm = vm(api, onWrong = { locked += it }, onSuccess = { lifted += it })
        vm.switchTo("b"); settle()
        assertEquals(listOf("b"), locked)
        assertTrue(lifted.isEmpty())
        api.login = LoginResult.Success
        api.state = PortalState.LoginRequired
        vm.switchTo("b"); settle()
        assertEquals(listOf("b"), lifted)
    }

    @Test fun removingAProfileDropsItsLock() = runTest {
        val removed = mutableListOf<String>()
        val vm = vm(null, onRemoved = { removed += it })
        vm.remove("b"); settle()
        assertEquals(listOf("b"), removed)
    }

    @Test fun failedRemoveKeepsTheLock() = runTest {
        val removed = mutableListOf<String>()
        val store = FakeStore(listOf(alice, bob)).also { it.removeReturnsFalse = true }
        val vm = vm(null, store, onRemoved = { removed += it })
        vm.remove("b"); settle()
        assertTrue(removed.isEmpty())
    }

    @Test fun unreachableOrUnknownPortalChangesNothing() = runTest {
        val api = FakePortal(state = PortalState.Unreachable("t"))
        val store = FakeStore(listOf(alice, bob))
        val vm = vm(api, store)
        vm.switchTo("b"); settle()
        assertEquals(listOf("state"), api.calls)
        assertEquals(R.string.msg_unreachable, vm.ui.value.message)
        assertTrue(store.calls.isEmpty())
        api.state = PortalState.Unknown("html")
        vm.switchTo("b"); settle()
        assertEquals(R.string.msg_site_changed, vm.ui.value.message)
        assertTrue(store.calls.isEmpty())
    }

    @Test fun deviceLimitOnSwitchIsExplainedAndNeverLocks() = runTest {
        val api = FakePortal(state = PortalState.LoginRequired, login = LoginResult.DeviceLimit(emptyList()))
        val vm = vm(api)
        vm.switchTo("b"); settle()
        assertEquals(R.string.device_limit_message, vm.ui.value.message)
        assertNull(vm.ui.value.wrongCredentialsProfileId)
        assertFalse(api.calls.toString(), "logout" in api.calls) // this device holds no session to end
    }

    @Test fun rejectedAndErrorOnSwitch() = runTest {
        val api = FakePortal(login = LoginResult.Rejected("Kota doldu"))
        val vm = vm(api)
        vm.switchTo("b"); settle()
        assertEquals(R.string.msg_login_rejected, vm.ui.value.message)
        assertEquals("Kota doldu", vm.ui.value.messageDetail)
        api.login = LoginResult.Error(RuntimeException())
        vm.switchTo("a"); settle()
        assertEquals(R.string.msg_connect_failed, vm.ui.value.message)
        assertNull(vm.ui.value.messageDetail)
    }

    @Test fun doubleTapSwitchRunsOnce() = runTest {
        val api = FakePortal(state = PortalState.LoginRequired)
        val vm = vm(api)
        vm.switchTo("b"); vm.switchTo("b"); settle()
        assertEquals(1, api.calls.count { it.startsWith("login") })
    }

    @Test fun removeSelectedClearsSelection() = runTest {
        val store = FakeStore(listOf(alice))
        val vm = vm(FakePortal(), store)
        runCurrent()
        assertEquals("a", vm.ui.value.selectedId)
        vm.remove("a"); settle()
        assertNull(vm.ui.value.selectedId)
        assertTrue(vm.ui.value.profiles.isEmpty())
    }

    @Test fun removeSelectedFallsBackToFirstRemaining() = runTest {
        val vm = vm(FakePortal(), FakeStore(listOf(alice, bob)))
        vm.remove("a"); settle()
        assertEquals("b", vm.ui.value.selectedId)
        assertEquals(listOf("b"), vm.ui.value.profiles.map { it.id })
    }

    @Test fun removeFailureBecomesMessage() = runTest {
        val vm = vm(FakePortal(), FakeStore(listOf(alice)).also { it.removeFails = true })
        vm.remove("a"); settle()
        assertEquals(R.string.msg_profile_action_failed, vm.ui.value.message)
    }

    @Test fun addValidatesAndFillsDefaultAlias() = runTest {
        val vm = vm(FakePortal(), FakeStore())
        vm.add("", "123", "pw"); settle()
        assertEquals(R.string.err_tc_length, vm.ui.value.formError)
        assertEquals(0, vm.ui.value.formVersion)
        vm.add("", "12345678901", ""); settle()
        assertEquals(R.string.err_password_blank, vm.ui.value.formError)
        vm.add("  ", "12345678901", "pw"); settle()
        assertNull(vm.ui.value.formError)
        assertEquals(1, vm.ui.value.formVersion)
        assertEquals(listOf("Profil 1"), vm.ui.value.profiles.map { it.alias })
        assertEquals("id0", vm.ui.value.selectedId) // first profile becomes selected
    }

    @Test fun uiStateNeverCarriesPasswordAndMasksTc() = runTest {
        val vm = vm(FakePortal())
        runCurrent()
        val item = vm.ui.value.profiles.first()
        assertEquals("•••••••1111", item.maskedTc)
        assertFalse(vm.ui.value.toString().contains("pwA"))
        assertFalse(vm.ui.value.toString().contains("11111111111"))
    }

    @Test fun passiveCollectionStartsLoaded() = runTest {
        val vm = vm(FakePortal())
        assertFalse(vm.ui.value.loaded)
        runCurrent()
        assertTrue(vm.ui.value.loaded)
        delay(1)
    }

    @Test fun switchToSelectedProfileWhileLoggedInDoesNothing() = runTest {
        val api = FakePortal(state = loggedIn)
        val store = FakeStore(listOf(alice, bob))
        val changed = mutableListOf<Unit>()
        val vm = vm(api, store, changed)
        vm.switchTo("a"); settle()
        assertEquals(listOf("state"), api.calls)
        assertTrue(store.calls.isEmpty())
        assertTrue(changed.isEmpty())
        assertNull(vm.ui.value.message)
    }

    @Test fun switchToSelectedProfileWhileLoggedOutOnlyLogsIn() = runTest {
        val api = FakePortal(state = PortalState.LoginRequired)
        val changed = mutableListOf<Unit>()
        val vm = vm(api, changed = changed)
        vm.switchTo("a"); settle()
        assertEquals(listOf("state", "login:11111111111:pwA"), api.calls)
        assertEquals(1, changed.size)
    }

    @Test fun switchToSelectedProfileOffGsbDoesNothing() = runTest {
        val store = FakeStore(listOf(alice, bob))
        val vm = ProfilesViewModel(portal = { null }, store = { store })
        vm.switchTo("a"); settle()
        assertTrue(store.calls.isEmpty())
        assertNull(vm.ui.value.message)
    }

    @Test fun failedSelectAbortsBeforeLogin() = runTest {
        val api = FakePortal(state = PortalState.LoginRequired)
        val store = FakeStore(listOf(alice, bob)).also { it.selectFails = true }
        val vm = vm(api, store)
        vm.switchTo("b"); settle()
        assertEquals(listOf("state"), api.calls)
        assertEquals(R.string.msg_profile_action_failed, vm.ui.value.message)
        assertEquals("a", vm.ui.value.selectedId)
    }

    @Test fun failedRemoveShowsMessageSuccessfulRemoveSignals() = runTest {
        val store = FakeStore(listOf(alice, bob))
        val changed = mutableListOf<Unit>()
        val vm = vm(FakePortal(), store, changed)
        store.removeReturnsFalse = true
        vm.remove("a"); settle()
        assertEquals(R.string.msg_profile_action_failed, vm.ui.value.message)
        assertTrue(changed.isEmpty())
        store.removeReturnsFalse = false
        vm.remove("a"); settle()
        assertEquals(1, changed.size)
    }

    @Test fun doubleTapAddAddsOnce() = runTest {
        val store = FakeStore().also { it.addDelayMs = 100 }
        val vm = vm(FakePortal(), store)
        vm.add("", "12345678901", "pw"); vm.add("", "12345678901", "pw"); settle()
        assertEquals(1, store.profiles.value.size)
    }

    @Test fun defaultAliasTakesFirstUnusedNumber() = runTest {
        val store = FakeStore(listOf(Profile("x", "Profil 1", "11111111111", "p"), Profile("y", "Profil 3", "22222222222", "p")))
        val vm = vm(FakePortal(), store)
        vm.add("", "12345678901", "pw"); settle()
        assertEquals("Profil 2", store.profiles.value.last().alias)
    }

    @Test fun switchWhileHomeConnectIsInFlightNeverOverlaps() = runTest {
        var active = 0
        var maxActive = 0
        val log = mutableListOf<String>()
        val api = object : PortalApi {
            private suspend fun <T> op(name: String, v: T): T {
                log += name
                active++
                maxActive = maxOf(maxActive, active)
                delay(1_000)
                active--
                return v
            }
            override suspend fun state(): PortalState = op("state", PortalState.LoginRequired)
            override suspend fun login(tc: String, password: String): LoginResult = op("login:$tc", LoginResult.Success)
            override suspend fun logout(): Boolean = op("logout", true)
            override suspend fun takeOver(tc: String, password: String, confirmed: io.github.yyusufak.yurtnet.core.ActiveSession): io.github.yyusufak.yurtnet.core.TakeOverResult =
            io.github.yyusufak.yurtnet.core.TakeOverResult.EndFailed
            override suspend fun activities(): ActivityPage? = null
        }
        val gate = PortalGate()
        val store = FakeStore(listOf(alice, bob))
        val home = HomeViewModel(
            portal = { api },
            profiles = { store },
            cache = StateCache(MemoryDataStore()),
            clock = { 0L },
            checkOnStart = false,
            gate = gate,
        )
        val vm = vm(api, store, gate = gate)
        home.connect()
        runCurrent()
        vm.switchTo("b")
        settle()
        assertEquals(1, maxActive)
        // Home connect (state, login a, state) ran to the end before the switch (state, login b) started.
        assertEquals(listOf("state", "login:11111111111", "state", "state", "login:22222222222"), log)
    }

    private class MemoryDataStore : androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences> {
        private val state = MutableStateFlow(androidx.datastore.preferences.core.emptyPreferences())
        override val data: kotlinx.coroutines.flow.Flow<androidx.datastore.preferences.core.Preferences> = state
        override suspend fun updateData(
            transform: suspend (androidx.datastore.preferences.core.Preferences) -> androidx.datastore.preferences.core.Preferences,
        ) = transform(state.value).also { state.value = it }
    }
}
