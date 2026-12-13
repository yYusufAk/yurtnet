package io.github.yyusufak.yurtnet.ui.profiles

import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.ActivityPage
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.PortalApi
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.data.Profile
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

        override suspend fun select(id: String) {
            calls += "select:$id"
            selectedId.value = id
        }

        override suspend fun add(alias: String, tc: String, password: String): Result<Profile> {
            if (tc.length != 11 || !tc.all { it in '0'..'9' }) {
                return Result.failure(IllegalArgumentException("TC kimlik no 11 haneli olmalı"))
            }
            if (password.isBlank()) return Result.failure(IllegalArgumentException("Şifre boş olamaz"))
            val p = Profile("id${profiles.value.size}", alias.trim(), tc, password)
            profiles.value = profiles.value + p
            if (selectedId.value == null) selectedId.value = p.id
            return Result.success(p)
        }

        override suspend fun remove(id: String) {
            if (removeFails) error("disk")
            val list = profiles.value.filterNot { it.id == id }
            if (selectedId.value == id) selectedId.value = list.firstOrNull()?.id
            profiles.value = list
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
        override suspend fun activities(): ActivityPage? = null
    }

    private val alice = Profile("a", "Ali", "11111111111", "pwA")
    private val bob = Profile("b", "Bob", "22222222222", "pwB")
    private val loggedIn = PortalState.LoggedIn("Ad Soyad", emptyList())

    private fun vm(
        portal: PortalApi?,
        store: FakeStore = FakeStore(listOf(alice, bob)),
        changed: MutableList<Unit> = mutableListOf(),
    ) = ProfilesViewModel(portal = { portal }, store = { store }, onPortalChanged = { changed += Unit })

    private fun TestScope.settle() = advanceUntilIdle()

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
        assertEquals("TC kimlik no 11 haneli olmalı", vm.ui.value.formError)
        assertEquals(0, vm.ui.value.formVersion)
        vm.add("", "12345678901", ""); settle()
        assertEquals("Şifre boş olamaz", vm.ui.value.formError)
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
}
