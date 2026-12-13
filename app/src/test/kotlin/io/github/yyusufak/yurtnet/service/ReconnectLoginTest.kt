package io.github.yyusufak.yurtnet.service

import io.github.yyusufak.yurtnet.core.ActivityPage
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.PortalApi
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.data.Profile
import io.github.yyusufak.yurtnet.net.PortalGate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconnectLoginTest {
    private val alice = Profile("a", "Ali", "11111111111", "pwA")
    private val bob = Profile("b", "Bob", "22222222222", "pwB")
    private val loggedIn = PortalState.LoggedIn("Ad Soyad", emptyList())

    private class Api(
        val states: ArrayDeque<PortalState>,
        var login: LoginResult = LoginResult.Success,
    ) : PortalApi {
        val calls = mutableListOf<String>()
        override suspend fun state(): PortalState { calls += "state"; return states.removeFirst() }
        override suspend fun login(tc: String, password: String): LoginResult { calls += "login:$tc"; return login }
        override suspend fun logout(): Boolean = true
        override suspend fun activities(): ActivityPage? = null
    }

    private class Setup(
        val api: Api?,
        var selected: Profile?,
        var locked: Boolean = false,
        var paused: Boolean = false,
    ) {
        val saved = mutableListOf<PortalState.LoggedIn>()
        val gate = PortalGate()
        val login = ReconnectLogin(
            gate = gate,
            portal = { api },
            selectedProfile = { selected },
            isLocked = { locked },
            isPaused = { paused },
            saveState = { saved += it },
        )
    }

    @Test fun logsInAndRefreshesQuotaOnce() = runTest {
        val api = Api(ArrayDeque(listOf(PortalState.LoginRequired, loggedIn)))
        val s = Setup(api, alice)
        assertEquals(LoginResult.Success, s.login.login(alice))
        assertEquals(listOf("state", "login:11111111111", "state"), api.calls)
        assertEquals(listOf(loggedIn), s.saved)
    }

    @Test fun alreadyLoggedInMeansNoSecondLogin() = runTest {
        val api = Api(ArrayDeque(listOf(loggedIn)))
        val s = Setup(api, alice)
        assertEquals(LoginResult.Success, s.login.login(alice))
        assertEquals(listOf("state"), api.calls)
        assertEquals(1, s.saved.size)
    }

    @Test fun pausedMeansNoRequestAtAll() = runTest {
        val api = Api(ArrayDeque())
        val s = Setup(api, alice, paused = true)
        assertTrue(s.login.login(alice) is LoginResult.Error)
        assertTrue(api.calls.isEmpty())
    }

    @Test fun lockedMeansWrongCredentialsAndNoRequest() = runTest {
        val api = Api(ArrayDeque())
        val s = Setup(api, alice, locked = true)
        assertTrue(s.login.login(alice) is LoginResult.WrongCredentials)
        assertTrue(api.calls.isEmpty())
    }

    @Test fun changedProfileMeansNoLoginWithTheStaleOne() = runTest {
        val api = Api(ArrayDeque())
        val s = Setup(api, bob)
        assertTrue(s.login.login(alice) is LoginResult.Error)
        assertTrue(api.calls.isEmpty())
    }

    @Test fun notOnGsbIsAnError() = runTest {
        val s = Setup(null, alice)
        assertTrue(s.login.login(alice) is LoginResult.Error)
    }

    @Test fun unknownPortalStateIsAnErrorWithoutLogin() = runTest {
        val api = Api(ArrayDeque(listOf(PortalState.Unknown("x"))))
        val s = Setup(api, alice)
        assertTrue(s.login.login(alice) is LoginResult.Error)
        assertEquals(listOf("state"), api.calls)
    }

    @Test fun wrongPasswordIsReturnedAndNothingSaved() = runTest {
        val api = Api(ArrayDeque(listOf(PortalState.LoginRequired)), LoginResult.WrongCredentials("x"))
        val s = Setup(api, alice)
        assertTrue(s.login.login(alice) is LoginResult.WrongCredentials)
        assertEquals(listOf("state", "login:11111111111"), api.calls)
        assertTrue(s.saved.isEmpty())
    }

    @Test fun runsInsideTheGate() = runTest {
        var busyDuring = false
        val s0 = Setup(Api(ArrayDeque(listOf(PortalState.LoginRequired, loggedIn))), alice)
        val s = ReconnectLogin(
            gate = s0.gate,
            portal = { busyDuring = s0.gate.busy.value; s0.api },
            selectedProfile = { alice }, isLocked = { false }, isPaused = { false }, saveState = {},
        )
        s.login(alice)
        assertTrue(busyDuring)
    }
}
