package io.github.yyusufak.yurtnet.ui.reset

import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.ActiveSession
import io.github.yyusufak.yurtnet.core.ActivityPage
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.PortalApi
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.core.ResetResult
import io.github.yyusufak.yurtnet.core.TakeOverResult
import io.github.yyusufak.yurtnet.data.Profile
import io.github.yyusufak.yurtnet.data.ProfileStore
import io.github.yyusufak.yurtnet.net.PortalGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ResetViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private class Store : ProfileStore {
        override val profiles = MutableStateFlow(listOf(Profile("a", "Ali", "11111111111", "old"), Profile("b", "Bob", "22222222222", "bob")))
        override val selectedId = MutableStateFlow<String?>("a")
        override val loadFailed = MutableStateFlow(false)
        override suspend fun select(id: String) = true
        override suspend fun add(alias: String, tc: String, password: String): Result<Profile> = Result.failure(UnsupportedOperationException())
        override suspend fun remove(id: String) = true
        override suspend fun update(id: String, alias: String, password: String): Boolean {
            profiles.value = profiles.value.map { if (it.id == id) it.copy(alias = alias, password = password) else it }
            return true
        }
    }

    private class Portal(var answer: ResetResult) : PortalApi {
        val sent = mutableListOf<String>()
        override suspend fun resetPassword(username: String, temporary: String, new: String): ResetResult {
            sent += "$username|$temporary|$new"
            return answer
        }
        override suspend fun state(): PortalState = PortalState.LoginRequired
        override suspend fun login(tc: String, password: String): LoginResult = LoginResult.Success
        override suspend fun logout() = true
        override suspend fun takeOver(tc: String, password: String, confirmed: ActiveSession): TakeOverResult = TakeOverResult.EndFailed
        override suspend fun activities(): ActivityPage? = null
    }

    private val store = Store()
    private val unlocked = mutableListOf<String>()

    private fun vm(portal: PortalApi?) = ResetViewModel({ portal }, { store }, PortalGate(), { unlocked += it })

    private fun passwords() = store.profiles.value.map { it.password }

    @Test fun opensWithTheSelectedProfilesNumber() = runTest {
        val vm = vm(null)
        vm.onOpen()
        advanceUntilIdle()
        assertEquals("11111111111", vm.ui.value.username)
    }

    @Test fun successSavesTheNewPasswordToThatProfileOnly() = runTest {
        val portal = Portal(ResetResult.Success)
        val vm = vm(portal)
        vm.onOpen()
        advanceUntilIdle()
        vm.submit("tmp", "new1", "new1")
        advanceUntilIdle()
        assertEquals(listOf("11111111111|tmp|new1"), portal.sent)
        assertEquals(listOf("new1", "bob"), passwords())
        assertEquals(listOf("a"), unlocked)
        assertEquals(R.string.reset_done_saved, vm.ui.value.message)
        assertEquals(1, vm.ui.value.doneVersion)
    }

    @Test fun differentNewPasswordsSendNothing() = runTest {
        val portal = Portal(ResetResult.Success)
        val vm = vm(portal)
        vm.setUsername("11111111111")
        vm.submit("tmp", "new1", "new2")
        advanceUntilIdle()
        assertEquals(emptyList<String>(), portal.sent)
        assertEquals(R.string.reset_mismatch, vm.ui.value.message)
    }

    @Test fun refusalAndUnclearAnswersKeepTheOldPassword() = runTest {
        val portal = Portal(ResetResult.Rejected("Geçici şifre hatalı"))
        val vm = vm(portal)
        vm.setUsername("11111111111")
        vm.submit("tmp", "new1", "new1")
        advanceUntilIdle()
        assertEquals(R.string.reset_refused, vm.ui.value.message)
        assertEquals("Geçici şifre hatalı", vm.ui.value.detail)

        portal.answer = ResetResult.Unconfirmed
        vm.submit("tmp", "new1", "new1")
        advanceUntilIdle()
        assertEquals(R.string.reset_unconfirmed, vm.ui.value.message)
        assertEquals(listOf("old", "bob"), passwords())
    }

    @Test fun offGsbSaysSo() = runTest {
        val vm = vm(null)
        vm.setUsername("11111111111")
        vm.submit("tmp", "new1", "new1")
        advanceUntilIdle()
        assertEquals(R.string.reset_not_sent, vm.ui.value.message)
    }
}
