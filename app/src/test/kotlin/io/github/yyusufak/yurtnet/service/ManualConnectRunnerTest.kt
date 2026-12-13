package io.github.yyusufak.yurtnet.service

import io.github.yyusufak.yurtnet.core.ActiveSession
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.data.Profile
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ManualConnectRunnerTest {
    private val alice = Profile("a", "Ali", "11111111111", "pwA")

    private class Rig(
        var profile: Profile? = null,
        var locked: Boolean = false,
        var onGsb: Boolean = true,
        var login: LoginResult = LoginResult.Success,
    ) {
        val events = mutableListOf<String>()

        fun runner() = ManualConnectRunner(
            selectedProfile = { profile },
            isLocked = { events += "locked?"; locked },
            isGsb = { events += "gsb?"; onGsb },
            login = { events += "login:${it.id}"; login },
            onLoggedIn = { events += "loggedIn:$it" },
            onWrongPassword = { events += "wrongPassword" },
        )
    }

    @Test fun noProfileDoesNothing() = runTest {
        val r = Rig(profile = null)
        assertEquals(ManualConnectOutcome.NO_PROFILE, r.runner().run())
        assertEquals(emptyList<String>(), r.events)
    }

    @Test fun lockedProfileNeverLogsIn() = runTest {
        val r = Rig(profile = alice, locked = true)
        assertEquals(ManualConnectOutcome.LOCKED, r.runner().run())
        assertEquals(listOf("locked?"), r.events)
    }

    @Test fun notOnGsbNeverLogsIn() = runTest {
        val r = Rig(profile = alice, onGsb = false)
        assertEquals(ManualConnectOutcome.NOT_ON_GSB, r.runner().run())
        assertEquals(listOf("locked?", "gsb?"), r.events)
    }

    @Test fun successLiftsPauseAndAttemptsThroughOnLoggedIn() = runTest {
        val r = Rig(profile = alice)
        assertEquals(ManualConnectOutcome.SUCCESS, r.runner().run())
        assertEquals(listOf("locked?", "gsb?", "login:a", "loggedIn:a"), r.events)
    }

    @Test fun wrongPasswordRaisesTheAlertAndNothingElse() = runTest {
        val r = Rig(profile = alice, login = LoginResult.WrongCredentials("x"))
        assertEquals(ManualConnectOutcome.WRONG_PASSWORD, r.runner().run())
        assertEquals(listOf("locked?", "gsb?", "login:a", "wrongPassword"), r.events)
    }

    @Test fun rejectedAndErrorAreAFailureWithoutSideEffects() = runTest {
        for (result in listOf(LoginResult.Rejected("no"), LoginResult.Error(IOException("x")))) {
            val r = Rig(profile = alice, login = result)
            assertEquals(ManualConnectOutcome.FAILED, r.runner().run())
            assertEquals(listOf("locked?", "gsb?", "login:a"), r.events)
        }
    }

    @Test fun deviceLimitIsReportedAndNothingElseHappens() = runTest {
        val r = Rig(profile = alice, login = LoginResult.DeviceLimit(listOf(ActiveSession("13-12-2026 01:06:24", "02-00-00-00-00-01"))))
        assertEquals(ManualConnectOutcome.DEVICE_LIMIT, r.runner().run())
        assertEquals(listOf("locked?", "gsb?", "login:a"), r.events) // no lock, no wrong-password alert, no onLoggedIn
    }
}
