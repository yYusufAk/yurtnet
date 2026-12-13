package io.github.yyusufak.yurtnet.service

import io.github.yyusufak.yurtnet.core.ActiveSession
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.Probe
import io.github.yyusufak.yurtnet.data.AutoAttempt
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
        var attempt: AutoAttempt = AutoAttempt.NONE,
        var now: Long = 10_000_000L,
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
            onLoginRefused = { events += "refused" },
            onLoggedIn = { events += "loggedIn" },
            onDeviceLimit = { events += "deviceLimit" },
            onServiceStart = { events += "serviceStart:$it" },
            loadAttempt = { attempt },
            saveAttempt = { attempt = it; events += "save:${it.failures}" },
            wallClock = { now },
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
        assertEquals(listOf("gsb", "probe", "login", "loggedIn", "save:0", "start", "serviceStart:true"), r.events)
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
        assertEquals(listOf("gsb", "probe", "login", "save:1", "start", "serviceStart:true"), r.events)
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
            loadAttempt = { AutoAttempt.NONE }, saveAttempt = {}, wallClock = { 0L },
        )
        try {
            boom.run()
            org.junit.Assert.fail("expected the failure to propagate (the worker fails closed)")
        } catch (e: IllegalStateException) {
        }
    }

    @Test fun aLoginInsideTheRateLimitWindowIsSkippedAndTheServiceTakesOver() = runTest {
        // The service (or an earlier event) logged in 10 s ago: no second login within the 60 s minimum.
        val r = Rig(profile = alice, attempt = AutoAttempt(10_000_000L - 10_000, 0))
        assertEquals(AutoLoginOutcome.DONE, r.runner().run())
        assertEquals(listOf("gsb", "probe", "start", "serviceStart:true"), r.events)
    }

    @Test fun afterTheWindowALoginIsAllowedAgain() = runTest {
        val r = Rig(profile = alice, attempt = AutoAttempt(10_000_000L - 61_000, 0))
        r.runner().run()
        assertTrue("login" in r.events)
    }

    @Test fun backOffAfterFailuresHoldsBackTheLoginLonger() = runTest {
        // Two failures: still the 60 s interval; but the stored count survives into the next failure.
        val r = Rig(profile = alice, attempt = AutoAttempt(10_000_000L - 61_000, 2), login = LoginResult.Error(IOException("x")))
        r.runner().run()
        assertEquals(3, r.attempt.failures) // saved with the new count
        assertEquals(10_000_000L, r.attempt.atMs)
    }

    @Test fun afterMaxFailuresNothingHappensByItself() = runTest {
        val r = Rig(profile = alice, attempt = AutoAttempt(0, 3))
        assertEquals(AutoLoginOutcome.DONE, r.runner().run())
        assertEquals(listOf("gsb", "probe"), r.events) // no login, no service start
    }

    @Test fun onlineClearsTheFailureCountSoAutomaticAttemptsResume() = runTest {
        val r = Rig(profile = alice, probe = Probe.Online, attempt = AutoAttempt(5, 3))
        r.runner().run()
        assertEquals(0, r.attempt.failures)
        assertEquals(listOf("gsb", "probe", "save:0", "start", "serviceStart:true"), r.events)
    }

    @Test fun aBusyGateRecordsNoAttempt() = runTest {
        val r = Rig(profile = alice, login = null)
        r.runner().run()
        assertEquals(AutoAttempt.NONE, r.attempt)
    }

    @Test fun wrongPasswordRecordsNoBackOff() = runTest {
        val r = Rig(profile = alice, login = LoginResult.WrongCredentials("x"))
        r.runner().run()
        assertEquals(AutoAttempt.NONE, r.attempt) // the profile is locked instead
    }

    @Test fun deviceLimitNotifiesCountsAsAFailureAndDoesNotStartTheService() = runTest {
        // The service would only try again; the three-try budget is shared by every automatic path.
        val r = Rig(profile = alice, login = LoginResult.DeviceLimit(listOf(ActiveSession("13-12-2026 01:06:24", "02-00-00-00-00-01"))))
        assertEquals(AutoLoginOutcome.DONE, r.runner().run())
        assertEquals(listOf("gsb", "probe", "login", "deviceLimit", "save:1"), r.events)
    }

    @Test fun aRefusedLoginNotifiesStopsAndStartsNothing() = runTest {
        val r = Rig(profile = alice, login = LoginResult.Rejected("Hesabınız kilitlendi."))
        assertEquals(AutoLoginOutcome.DONE, r.runner().run())
        assertEquals(listOf("gsb", "probe", "login", "refused"), r.events)
        assertEquals(AutoAttempt.NONE, r.attempt) // the profile is blocked instead
    }

    @Test fun aLoginThatWasNotSentIsNotAnAttempt() = runTest {
        val r = Rig(profile = alice, login = LoginResult.Error(LoginSkipped("selected profile changed")))
        assertEquals(AutoLoginOutcome.DONE, r.runner().run())
        assertEquals(AutoAttempt.NONE, r.attempt)
    }

    @Test fun afterEnoughDeviceLimitFailuresTheWorkerGivesUp() = runTest {
        val r = Rig(profile = alice, attempt = AutoAttempt(10_000_000L - 600_000L, 3), login = LoginResult.DeviceLimit(emptyList()))
        assertEquals(AutoLoginOutcome.DONE, r.runner().run())
        assertFalse(r.events.toString(), "login" in r.events || "start" in r.events)
    }
}
