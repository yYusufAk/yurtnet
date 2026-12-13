package io.github.yyusufak.yurtnet.service

import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.Probe
import io.github.yyusufak.yurtnet.data.Profile
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoLoginRunnerTest {
    private val alice = Profile("a", "Ali", "11111111111", "pwA")

    private class Rig(
        var settingOn: Boolean = true,
        var paused: Boolean = false,
        var serviceActive: Boolean = false,
        var profile: Profile? = null,
        var locked: Boolean = false,
        var onGsb: Boolean = true,
        var probe: Probe = Probe.CaptivePortal,
        var login: LoginResult? = LoginResult.Success,
        var serviceStarts: Boolean = true,
    ) {
        val events = mutableListOf<String>()

        fun runner() = AutoLoginRunner(
            settingOn = { settingOn },
            isPaused = { paused },
            serviceActive = { serviceActive },
            selectedProfile = { profile },
            isLocked = { locked },
            isGsb = { events += "gsb"; onGsb },
            probe = { events += "probe"; probe },
            tryLogin = { events += "login"; login },
            startService = { events += "start"; serviceStarts },
            onWrongPassword = { events += "wrongPassword" },
            onLoggedIn = { events += "loggedIn" },
            onServiceStart = { events += "serviceStart:$it" },
        )
    }

    @Test fun settingOffReportsDisabledSoTheWorkerCanCleanUp() = runTest {
        val r = Rig(settingOn = false, profile = alice)
        assertEquals(AutoLoginOutcome.DISABLED, r.runner().run())
        assertTrue(r.events.isEmpty())
    }

    @Test fun aRunningServiceMeansNothingToDo() = runTest {
        val r = Rig(serviceActive = true, profile = alice)
        assertEquals(AutoLoginOutcome.DONE, r.runner().run())
        assertTrue(r.events.isEmpty())
    }

    @Test fun pausedLockedOrWithoutProfileOrNotGsbDoNothing() = runTest {
        for (r in listOf(
            Rig(paused = true, profile = alice),
            Rig(locked = true, profile = alice),
            Rig(profile = null),
            Rig(profile = alice, onGsb = false),
        )) {
            assertEquals(AutoLoginOutcome.DONE, r.runner().run())
            assertFalse("login/start must not happen: ${r.events}", "login" in r.events || "start" in r.events)
        }
    }

    @Test fun captiveLogsInThenStartsTheService() = runTest {
        val r = Rig(profile = alice)
        assertEquals(AutoLoginOutcome.DONE, r.runner().run())
        assertEquals(listOf("gsb", "probe", "login", "loggedIn", "start", "serviceStart:true"), r.events)
    }

    @Test fun onlineOnlyStartsTheService() = runTest {
        val r = Rig(profile = alice, probe = Probe.Online)
        assertEquals(AutoLoginOutcome.DONE, r.runner().run())
        assertEquals(listOf("gsb", "probe", "start", "serviceStart:true"), r.events)
    }

    @Test fun wrongPasswordNotifiesAndNeverStartsTheService() = runTest {
        val r = Rig(profile = alice, login = LoginResult.WrongCredentials("x"))
        assertEquals(AutoLoginOutcome.DONE, r.runner().run())
        assertEquals(listOf("gsb", "probe", "login", "wrongPassword"), r.events)
    }

    @Test fun aBusyGateAsksForARetryAndStartsNothing() = runTest {
        val r = Rig(profile = alice, login = null)
        assertEquals(AutoLoginOutcome.RETRY, r.runner().run())
        assertEquals(listOf("gsb", "probe", "login"), r.events)
    }

    @Test fun aFailedLoginStillHandsOverToTheServiceWhichRetriesWithBackoff() = runTest {
        val r = Rig(profile = alice, login = LoginResult.Error(IOException("x")))
        assertEquals(AutoLoginOutcome.DONE, r.runner().run())
        assertEquals(listOf("gsb", "probe", "login", "start", "serviceStart:true"), r.events)
    }

    @Test fun aRefusedServiceStartIsReportedSoTheFallbackCanBeScheduled() = runTest {
        val r = Rig(profile = alice, serviceStarts = false)
        assertEquals(AutoLoginOutcome.DONE, r.runner().run())
        assertEquals("serviceStart:false", r.events.last())
    }

    @Test fun anUnexpectedFailureIsNotSwallowedByTheRunner() = runTest {
        val boom = AutoLoginRunner(
            settingOn = { true }, isPaused = { false }, serviceActive = { false },
            selectedProfile = { alice }, isLocked = { error("disk") },
            isGsb = { true }, probe = { Probe.CaptivePortal }, tryLogin = { null },
            startService = { true }, onWrongPassword = {}, onLoggedIn = {}, onServiceStart = {},
        )
        try {
            boom.run()
            org.junit.Assert.fail("expected the failure to propagate (the worker fails closed)")
        } catch (e: IllegalStateException) {
        }
    }
}
