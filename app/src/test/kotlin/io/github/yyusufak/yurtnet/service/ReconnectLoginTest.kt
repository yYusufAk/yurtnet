package io.github.yyusufak.yurtnet.service

import io.github.yyusufak.yurtnet.core.ActiveSession
import io.github.yyusufak.yurtnet.core.ActivityPage
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.PortalApi
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.data.Profile
import io.github.yyusufak.yurtnet.net.PortalGate
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        override suspend fun takeOver(tc: String, password: String, confirmed: io.github.yyusufak.yurtnet.core.ActiveSession): io.github.yyusufak.yurtnet.core.TakeOverResult =
            io.github.yyusufak.yurtnet.core.TakeOverResult.EndFailed
        override suspend fun activities(): ActivityPage? = null
    }

    private class Setup(
        val api: Api?,
        var selected: Profile?,
        var locked: Boolean = false,
        var paused: Boolean = false,
        var refusedAlready: Boolean = false,
    ) {
        val refusals = mutableListOf<String>()
        val saved = mutableListOf<PortalState.LoggedIn>()
        val savedFor = mutableListOf<String>()
        val gate = PortalGate()
        val locks = mutableListOf<String>()
        var pending: String? = null
        var lockFails = false
        val login = ReconnectLogin(
            gate = gate,
            portal = { api },
            selectedProfile = { selected },
            isLocked = { locked },
            isRefused = { refusedAlready },
            blockRefused = { refusals += it },
            isPaused = { paused },
            saveState = { s, id -> saved += s; savedFor += id },
            lock = { if (lockFails) error("disk"); locks += it },
            markPending = { pending = it },
            clearPending = { pending = null },
        )
    }

    @Test fun logsInAndRefreshesQuotaOnce() = runTest {
        val api = Api(ArrayDeque(listOf(PortalState.LoginRequired, loggedIn)))
        val s = Setup(api, alice)
        assertEquals(LoginResult.Success, s.login.login(alice))
        assertEquals(listOf("state", "login:11111111111", "state"), api.calls)
        assertEquals(listOf(loggedIn), s.saved)
        assertEquals(listOf(alice.id), s.savedFor) // the quota alerts are kept per profile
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

    @Test fun aRefusedProfileGetsNoAutomaticRequestAtAll() = runTest {
        val api = Api(ArrayDeque())
        val s = Setup(api, alice, refusedAlready = true)
        assertTrue(s.login.login(alice) is LoginResult.Rejected)
        assertTrue(api.calls.isEmpty())
    }

    @Test fun aRefusalIsRecordedSoNothingAutomaticRepeatsIt() = runTest {
        val api = Api(ArrayDeque(listOf(PortalState.LoginRequired)), login = LoginResult.Rejected("hesap kilitlendi"))
        val s = Setup(api, alice)
        assertTrue(s.login.login(alice) is LoginResult.Rejected)
        assertEquals(listOf(alice.id), s.refusals)
        assertTrue(s.locks.isEmpty()) // not the wrong-password lock: the user may try again
        assertEquals(null, s.pending) // the outcome is known, so the marker is gone
    }

    @Test fun preflightRefusalsAreMarkedAsNotSent() = runTest {
        val s = Setup(Api(ArrayDeque()), bob, paused = true)
        assertTrue(s.login.login(alice).wasSkipped())
        assertTrue(Setup(null, alice).login.login(alice).wasSkipped()) // not on GSB
        assertEquals(false, LoginResult.Error(java.io.IOException("x")).wasSkipped())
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

    @Test fun wrongPasswordIsLockedByTheLoginItselfAndMarkerCleared() = runTest {
        val api = Api(ArrayDeque(listOf(PortalState.LoginRequired)), LoginResult.WrongCredentials("x"))
        val s = Setup(api, alice)
        s.login.login(alice)
        assertEquals(listOf("a"), s.locks)
        assertEquals(null, s.pending)
    }

    @Test fun markerIsSetBeforeTheRequestAndClearedAfter() = runTest {
        var markerDuringLogin: String? = "unset"
        lateinit var s: Setup
        val api = object : PortalApi {
            override suspend fun state(): PortalState = PortalState.LoginRequired
            override suspend fun login(tc: String, password: String): LoginResult {
                markerDuringLogin = s.pending
                return LoginResult.Success
            }
            override suspend fun logout(): Boolean = true
            override suspend fun takeOver(tc: String, password: String, confirmed: io.github.yyusufak.yurtnet.core.ActiveSession): io.github.yyusufak.yurtnet.core.TakeOverResult =
            io.github.yyusufak.yurtnet.core.TakeOverResult.EndFailed
            override suspend fun activities(): ActivityPage? = null
        }
        s = Setup(null, alice)
        val login = ReconnectLogin(
            s.gate, { api }, { alice }, { false }, { false }, { _, _ -> },
            lock = {}, markPending = { s.pending = it }, clearPending = { s.pending = null },
        )
        login.login(alice)
        assertEquals("a", markerDuringLogin)
        assertEquals(null, s.pending)
    }

    @Test fun markerWriteFailureMeansNoRequest() = runTest {
        val api = Api(ArrayDeque(listOf(PortalState.LoginRequired)))
        val login = ReconnectLogin(
            PortalGate(), { api }, { alice }, { false }, { false }, { _, _ -> },
            markPending = { error("disk") },
        )
        try {
            login.login(alice)
            org.junit.Assert.fail("expected failure")
        } catch (e: IllegalStateException) {
            // fail closed: propagates so the loop stops
        }
        assertEquals(listOf("state"), api.calls) // no login request
    }

    @Test fun lockWriteFailureLeavesTheMarkerSoNextStartFailsClosed() = runTest {
        val api = Api(ArrayDeque(listOf(PortalState.LoginRequired)), LoginResult.WrongCredentials("x"))
        val s = Setup(api, alice).also { it.lockFails = true }
        try {
            s.login.login(alice)
            org.junit.Assert.fail("expected failure")
        } catch (e: IllegalStateException) {
        }
        assertEquals("a", s.pending)
    }

    @Test fun cancellationDuringLoginStillRecordsTheWrongPassword() = runTest {
        val api = object : PortalApi {
            override suspend fun state(): PortalState = PortalState.LoginRequired
            override suspend fun login(tc: String, password: String): LoginResult {
                kotlinx.coroutines.delay(1_000)
                return LoginResult.WrongCredentials("x")
            }
            override suspend fun logout(): Boolean = true
            override suspend fun takeOver(tc: String, password: String, confirmed: io.github.yyusufak.yurtnet.core.ActiveSession): io.github.yyusufak.yurtnet.core.TakeOverResult =
            io.github.yyusufak.yurtnet.core.TakeOverResult.EndFailed
            override suspend fun activities(): ActivityPage? = null
        }
        val s = Setup(null, alice)
        val locks = mutableListOf<String>()
        var pending: String? = null
        val login = ReconnectLogin(
            s.gate, { api }, { alice }, { false }, { false }, { _, _ -> },
            lock = { locks += it }, markPending = { pending = it }, clearPending = { pending = null },
        )
        val job = launch { login.login(alice) }
        runCurrent()
        assertEquals("a", pending) // request in flight
        job.cancel() // Kes / Wi-Fi lost / setting off
        advanceUntilIdle()
        assertEquals(listOf("a"), locks)
        assertEquals(null, pending)
    }

    @Test fun stalePendingMarkerFailsClosed() = runTest {
        val locked = mutableListOf<String>()
        var pending: String? = "a"
        assertTrue(failClosedOnPendingLogin({ pending }, { locked += it }, { pending = null }))
        assertEquals(listOf("a"), locked)
        assertEquals(null, pending)
        assertFalse(failClosedOnPendingLogin({ pending }, { locked += it }, { pending = null }))
        assertEquals(listOf("a"), locked)
    }

    @Test fun runsInsideTheGate() = runTest {
        var busyDuring = false
        val s0 = Setup(Api(ArrayDeque(listOf(PortalState.LoginRequired, loggedIn))), alice)
        val s = ReconnectLogin(
            gate = s0.gate,
            portal = { busyDuring = s0.gate.busy.value; s0.api },
            selectedProfile = { alice }, isLocked = { false }, isPaused = { false }, saveState = { _, _ -> },
        )
        s.login(alice)
        assertTrue(busyDuring)
    }

    @Test fun tryLoginSkipsWhenTheGateIsBusyAndNeverWaits() = runTest {
        val api = Api(ArrayDeque(listOf(PortalState.LoginRequired, loggedIn)))
        val s = Setup(api, alice)
        var result: LoginResult? = LoginResult.Success
        s.gate.withPortal {
            result = s.login.tryLogin(alice) // would deadlock if it waited
        }
        assertEquals(null, result)
        assertTrue(api.calls.isEmpty())
    }

    @Test fun tryLoginRunsTheSameCheckedPathWhenTheGateIsFree() = runTest {
        val api = Api(ArrayDeque(listOf(PortalState.LoginRequired, loggedIn)))
        val s = Setup(api, alice)
        assertEquals(LoginResult.Success, s.login.tryLogin(alice))
        assertEquals(listOf("state", "login:11111111111", "state"), api.calls)
        assertEquals(listOf(alice.id), s.savedFor)
        assertEquals(null, s.pending)

        val paused = Setup(Api(ArrayDeque()), alice, paused = true)
        assertTrue(paused.login.tryLogin(alice) is LoginResult.Error)
        val locked = Setup(Api(ArrayDeque()), alice, locked = true)
        assertTrue(locked.login.tryLogin(alice) is LoginResult.WrongCredentials)
    }

    @Test fun aStaleMarkerFoundInsideTheGateBlocksTheLoginAndIsNotOverwritten() = runTest {
        val api = Api(ArrayDeque(listOf(PortalState.LoginRequired)))
        var marker: String? = "a" // an earlier login died mid-request
        var checked = 0
        val login = ReconnectLogin(
            PortalGate(), { api }, { alice }, { false }, { false }, { _, _ -> },
            markPending = { marker = it },
            failClosedOnStale = { checked++; true },
        )
        assertTrue(login.tryLogin(alice) is LoginResult.WrongCredentials)
        assertEquals(1, checked)
        assertEquals(listOf("state"), api.calls) // no login request
        assertEquals("a", marker) // markPending was never reached
    }

    @Test fun theStaleCheckOnlyRunsRightBeforeARealLogin() = runTest {
        var checked = 0
        val api = Api(ArrayDeque(listOf(loggedIn)))
        val login = ReconnectLogin(
            PortalGate(), { api }, { alice }, { false }, { false }, { _, _ -> },
            failClosedOnStale = { checked++; false },
        )
        login.tryLogin(alice) // already logged in: no login, no check
        assertEquals(0, checked)
    }

    @Test fun deviceLimitAfterTheLoginRequestIsReturnedAsIsAndNeverLocks() = runTest {
        val sessions = listOf(ActiveSession("13-12-2026 01:06:24", "02-00-00-00-00-01"))
        val api = Api(ArrayDeque(listOf(PortalState.LoginRequired)), LoginResult.DeviceLimit(sessions))
        val s = Setup(api, alice)
        assertEquals(LoginResult.DeviceLimit(sessions), s.login.login(alice))
        assertEquals(listOf("state", "login:11111111111"), api.calls)
        assertTrue(s.locks.isEmpty())
        assertEquals(null, s.pending)
        assertTrue(s.saved.isEmpty())
    }
}
