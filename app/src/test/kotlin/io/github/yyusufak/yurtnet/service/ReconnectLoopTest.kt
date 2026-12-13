package io.github.yyusufak.yurtnet.service

import io.github.yyusufak.yurtnet.core.ActiveSession
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.Probe
import io.github.yyusufak.yurtnet.core.ReconnectPolicy
import io.github.yyusufak.yurtnet.data.Profile
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconnectLoopTest {

    private val alice = Profile("a", "Ali", "11111111111", "pwA")
    private val bob = Profile("b", "Bob", "22222222222", "pwB")

    /** Drives [ReconnectLoop] with scripted probes and logins on a fake clock. */
    private class Harness {
        var now = 1_000_000L
        var probeCost = 0L
        var probes = ArrayDeque<Probe>()
        var probeThrows = false
        var selected: Profile? = null
        val locked = mutableSetOf<String>()
        val refused = mutableSetOf<String>()
        var paused = false
        var loginResults = ArrayDeque<LoginResult>()
        val logins = mutableListOf<Profile>()
        var loggedInCount = 0
        var deviceLimitCount = 0
        val samples = mutableListOf<ProbeSample>()
        val statuses = mutableListOf<ServiceStatus>()

        val loop = ReconnectLoop(
            policy = ReconnectPolicy(),
            probe = {
                now += probeCost
                if (probeThrows) error("boom")
                probes.removeFirst()
            },
            profile = { selected },
            isLocked = { it in locked },
            lock = { locked += it },
            isRefused = { it in refused },
            blockAuto = { refused += it },
            login = { p ->
                logins += p
                loginResults.removeFirst()
            },
            onLoggedIn = { loggedInCount++ },
            isPaused = { paused },
            clock = { now },
            wallClock = { now + 5 },
            onSample = { samples += it },
            onStatus = { statuses += it },
            onDeviceLimit = { deviceLimitCount++ },
        )

        /** One 30 s round. */
        suspend fun round(probe: Probe, vararg login: LoginResult): StepResult {
            probes += probe
            loginResults += login
            val r = loop.step()
            now += 30_000
            return r
        }
    }

    @Test fun captiveLogsInOnceThenBacksOff() = runTest {
        val h = Harness().apply { selected = alice }
        assertEquals(StepResult.Continue, h.round(Probe.CaptivePortal, LoginResult.Error(RuntimeException("x"))))
        assertEquals(1, h.logins.size)
        // 30 s later: still captive, but the 60 s minimum interval has not passed.
        assertEquals(StepResult.Continue, h.round(Probe.CaptivePortal))
        assertEquals(1, h.logins.size)
        assertEquals(ServiceStatus.RetryLater, h.statuses.last())
        // 60 s after the first attempt: allowed again.
        assertEquals(StepResult.Continue, h.round(Probe.CaptivePortal, LoginResult.Error(RuntimeException("x"))))
        assertEquals(2, h.logins.size)
    }

    @Test fun repeatedFailuresBackOffBeyondSixtySeconds() = runTest {
        val h = Harness().apply { selected = alice }
        // Each failed attempt, then idle rounds until the next attempt; count attempts over 20 minutes.
        repeat(40) {
            h.probes += Probe.CaptivePortal
            h.loginResults += LoginResult.Error(RuntimeException("x"))
            h.loop.step()
            h.now += 30_000
        }
        // Without back-off 20 minutes at 60 s would be 20 attempts; with it clearly fewer.
        assertTrue("attempts=${h.logins.size}", h.logins.size in 6..11)
    }

    @Test fun successButStillCaptiveCountsAsFailure() = runTest {
        val h = Harness().apply { selected = alice }
        // Every login "succeeds" but the very next probe is captive again: must still back off, not loop at 60 s.
        repeat(40) {
            h.probes += Probe.CaptivePortal
            h.loginResults += LoginResult.Success
            h.loop.step()
            h.now += 30_000
        }
        assertTrue("attempts=${h.logins.size}", h.logins.size in 6..11)
    }

    @Test fun successThenOnlineResetsFailures() = runTest {
        val h = Harness().apply { selected = alice }
        h.round(Probe.CaptivePortal, LoginResult.Success)
        assertEquals(1, h.loggedInCount)
        h.round(Probe.Online)
        // Session dropped later: the first attempt after being online again is not delayed by old failures.
        h.now += 120_000
        h.round(Probe.CaptivePortal, LoginResult.Success)
        assertEquals(2, h.logins.size)
        assertEquals(2, h.loggedInCount)
    }

    @Test fun lockedProfileNeverLogsInAndStops() = runTest {
        val h = Harness().apply { selected = alice; locked += "a" }
        val r = h.round(Probe.CaptivePortal)
        assertEquals(StepResult.Stop(LoopStop.WRONG_CREDENTIALS), r)
        assertTrue(h.logins.isEmpty())
    }

    @Test fun lockOfAnotherProfileDoesNotBlock() = runTest {
        val h = Harness().apply { selected = bob; locked += "a" }
        assertEquals(StepResult.Continue, h.round(Probe.CaptivePortal, LoginResult.Success))
        assertEquals(listOf(bob), h.logins)
    }

    @Test fun userPausedStopsWithoutProbingOrLogin() = runTest {
        val h = Harness().apply { selected = alice; paused = true }
        assertEquals(StepResult.Stop(LoopStop.USER_PAUSED), h.loop.step())
        assertTrue(h.logins.isEmpty())
        assertTrue(h.samples.isEmpty())
    }

    @Test fun pauseDuringLoginStopsButStillLocksARefusedPassword() = runTest {
        val h = Harness()
        val loop = ReconnectLoop(
            policy = ReconnectPolicy(), probe = { Probe.CaptivePortal }, profile = { alice },
            isLocked = { false }, lock = { h.locked += it },
            login = { h.paused = true; LoginResult.WrongCredentials("x") },
            onLoggedIn = {}, isPaused = { h.paused }, clock = { h.now }, wallClock = { h.now },
            onSample = {}, onStatus = {},
        )
        assertEquals(StepResult.Stop(LoopStop.USER_PAUSED), loop.step())
        assertEquals(setOf("a"), h.locked)
    }

    @Test fun failingProfileStoreStopsWithoutLogin() = runTest {
        val h = Harness()
        val logins = mutableListOf<Profile>()
        val loop = ReconnectLoop(
            policy = ReconnectPolicy(), probe = { Probe.CaptivePortal }, profile = { error("keystore") },
            isLocked = { false }, lock = {}, login = { logins += it; LoginResult.Success },
            onLoggedIn = {}, isPaused = { false }, clock = { h.now }, wallClock = { h.now },
            onSample = {}, onStatus = {},
        )
        assertEquals(StepResult.Stop(LoopStop.ERROR), loop.step())
        assertTrue(logins.isEmpty())
    }

    @Test fun failingLockStoreStopsWithoutLogin() = runTest {
        val h = Harness()
        val logins = mutableListOf<Profile>()
        val loop = ReconnectLoop(
            policy = ReconnectPolicy(), probe = { Probe.CaptivePortal }, profile = { alice },
            isLocked = { throw java.io.IOException("datastore") }, lock = {},
            login = { logins += it; LoginResult.Success },
            onLoggedIn = {}, isPaused = { false }, clock = { h.now }, wallClock = { h.now },
            onSample = {}, onStatus = {},
        )
        assertEquals(StepResult.Stop(LoopStop.ERROR), loop.step())
        assertTrue(logins.isEmpty())
    }

    @Test fun throwingLoginStops() = runTest {
        val h = Harness()
        val loop = ReconnectLoop(
            policy = ReconnectPolicy(), probe = { Probe.CaptivePortal }, profile = { alice },
            isLocked = { false }, lock = {}, login = { error("marker write failed") },
            onLoggedIn = {}, isPaused = { false }, clock = { h.now }, wallClock = { h.now },
            onSample = {}, onStatus = {},
        )
        assertEquals(StepResult.Stop(LoopStop.ERROR), loop.step())
    }

    @Test fun cancellationIsNotSwallowed() = runTest {
        val h = Harness()
        val loop = ReconnectLoop(
            policy = ReconnectPolicy(), probe = { Probe.CaptivePortal }, profile = { alice },
            isLocked = { false }, lock = {}, login = { throw kotlinx.coroutines.CancellationException("x") },
            onLoggedIn = {}, isPaused = { false }, clock = { h.now }, wallClock = { h.now },
            onSample = {}, onStatus = {},
        )
        try {
            loop.step()
            org.junit.Assert.fail("expected cancellation")
        } catch (e: kotlinx.coroutines.CancellationException) {
            // expected
        }
    }

    @Test fun noWifiStops() = runTest {
        val h = Harness().apply { selected = alice }
        assertEquals(StepResult.Stop(LoopStop.LEFT_GSB), h.round(Probe.NoWifi))
        assertEquals(ServiceStatus.NotOnGsb, h.statuses.last())
        assertTrue(h.logins.isEmpty())
        assertTrue("NoWifi is not a quality sample", h.samples.isEmpty())
    }

    @Test fun wrongCredentialsLocksAndStops() = runTest {
        val h = Harness().apply { selected = alice }
        val r = h.round(Probe.CaptivePortal, LoginResult.WrongCredentials("x"))
        assertEquals(StepResult.Stop(LoopStop.WRONG_CREDENTIALS), r)
        assertEquals(setOf("a"), h.locked)
        assertEquals(0, h.loggedInCount)
    }

    @Test fun captiveWithoutProfileStops() = runTest {
        val h = Harness().apply { selected = null }
        assertEquals(StepResult.Stop(LoopStop.NO_PROFILE), h.round(Probe.CaptivePortal))
        assertTrue(h.logins.isEmpty())
    }

    @Test fun onlineWaitsAndReportsLatency() = runTest {
        val h = Harness().apply { selected = alice; probeCost = 48 }
        assertEquals(StepResult.Continue, h.round(Probe.Online))
        assertEquals(ServiceStatus.Connected(48), h.statuses.last())
        assertEquals(listOf(ProbeSample(1_000_048 + 5, 48)), h.samples)
        assertTrue(h.logins.isEmpty())
    }

    @Test fun nonOnlineProbesEmitNullLatency() = runTest {
        val h = Harness().apply { selected = alice; probeCost = 10 }
        h.round(Probe.CaptivePortal, LoginResult.Error(RuntimeException("x")))
        assertNull(h.samples.single().latencyMs)
    }

    @Test fun loggingInStatusIsShownDuringLogin() = runTest {
        val h = Harness().apply { selected = alice }
        h.round(Probe.CaptivePortal, LoginResult.Success)
        assertEquals(listOf(ServiceStatus.LoggingIn, ServiceStatus.Connected(null)), h.statuses)
    }

    @Test fun probeFailureSkipsTheRound() = runTest {
        val h = Harness().apply { selected = alice; probeThrows = true }
        assertEquals(StepResult.Continue, h.loop.step())
        assertTrue(h.logins.isEmpty())
        assertNull(h.samples.single().latencyMs)
    }

    @Test fun changingTheProfileResetsTheBackOff() = runTest {
        val h = Harness().apply { selected = alice }
        h.round(Probe.CaptivePortal, LoginResult.Error(RuntimeException("x")))
        h.selected = bob
        // 30 s later, normally still inside the 60 s window; a new profile gets its attempt at once.
        h.round(Probe.CaptivePortal, LoginResult.Success)
        assertEquals(listOf(alice, bob), h.logins)
    }

    @Test fun resetClearsBackOff() = runTest {
        val h = Harness().apply { selected = alice }
        h.round(Probe.CaptivePortal, LoginResult.Error(RuntimeException("x")))
        h.loop.reset()
        h.round(Probe.CaptivePortal, LoginResult.Success)
        assertEquals(2, h.logins.size)
        assertFalse(h.locked.isNotEmpty())
    }

    private val limit = LoginResult.DeviceLimit(listOf(ActiveSession("13-12-2026 01:06:24", "02-00-00-00-00-01")))

    @Test fun deviceLimitBacksOffNeverLocksAndKeepsTheLoopRunning() = runTest {
        val h = Harness().apply { selected = alice }
        assertEquals(StepResult.Continue, h.round(Probe.CaptivePortal, limit))
        assertEquals(ServiceStatus.RetryLater, h.statuses.last())
        assertTrue(h.locked.isEmpty())
        // still inside the 60 s window: no second login
        assertEquals(StepResult.Continue, h.round(Probe.CaptivePortal))
        assertEquals(1, h.logins.size)
        assertTrue(h.locked.isEmpty() && h.refused.isEmpty())
    }

    @Test fun afterThreeDeviceLimitAnswersNoCredentialsAreSentForHours() = runTest {
        val h = Harness().apply { selected = alice }
        // Two days of captive rounds, 30 s apart: only the first three tries may ever reach the portal.
        repeat(2 * 24 * 120) {
            h.probes += Probe.CaptivePortal
            h.loginResults += limit
            assertEquals(StepResult.Continue, h.loop.step())
            h.now += 30_000
        }
        assertEquals(3, h.logins.size)
        assertEquals(ServiceStatus.DeviceLimitHeld, h.statuses.last())
        assertEquals(1, h.deviceLimitCount) // announced once
        assertTrue(h.locked.isEmpty() && h.refused.isEmpty())
        // Probing went on all the time.
        assertTrue(h.samples.size > 5_000)
    }

    @Test fun theHoldSlowsTheRoundsDownAndEndsWithItsReasons() = runTest {
        val h = Harness().apply { selected = alice }
        assertEquals(30_000L, h.loop.nextDelayMs(30_000))
        repeat(2) { h.round(Probe.CaptivePortal, limit); h.now += 120_000 }
        assertEquals(30_000L, h.loop.nextDelayMs(30_000)) // two answers: still trying
        h.round(Probe.CaptivePortal, limit)
        assertTrue(h.loop.isHeld)
        assertEquals(HELD_INTERVAL_MS, h.loop.nextDelayMs(30_000))
        h.round(Probe.CaptivePortal) // held round: no login
        assertEquals(3, h.logins.size)
        assertEquals(HELD_INTERVAL_MS, h.loop.nextDelayMs(30_000))
        h.round(Probe.Online)
        assertFalse(h.loop.isHeld)
        assertEquals(30_000L, h.loop.nextDelayMs(30_000))
    }

    @Test fun theDeviceLimitHoldEndsWhenTheProbeIsOnlineAgain() = runTest {
        val h = Harness().apply { selected = alice }
        repeat(3) { h.round(Probe.CaptivePortal, limit); h.now += 120_000 }
        h.round(Probe.CaptivePortal)
        assertEquals(3, h.logins.size)
        h.round(Probe.Online) // the user connected on purpose (or the other device let go)
        h.now += 120_000
        h.round(Probe.CaptivePortal, limit)
        assertEquals(4, h.logins.size)
    }

    @Test fun theDeviceLimitHoldEndsWhenTheSelectedProfileChanges() = runTest {
        val h = Harness().apply { selected = alice }
        repeat(3) { h.round(Probe.CaptivePortal, limit); h.now += 120_000 }
        h.selected = bob
        h.round(Probe.CaptivePortal, LoginResult.Success)
        assertEquals(listOf(alice, alice, alice, bob), h.logins)
    }

    @Test fun theDeviceLimitHoldEndsOnReset() = runTest {
        val h = Harness().apply { selected = alice }
        repeat(3) { h.round(Probe.CaptivePortal, limit); h.now += 120_000 }
        h.loop.reset()
        h.round(Probe.CaptivePortal, LoginResult.Success)
        assertEquals(4, h.logins.size)
    }

    @Test fun aRefusedLoginBlocksTheProfileAndStopsTheLoopAfterOnePost() = runTest {
        // An error page with a message nobody knows: one POST, then the loop ends; a restarted loop does not try again.
        val h = Harness().apply { selected = alice }
        assertEquals(StepResult.Stop(LoopStop.LOGIN_REFUSED), h.round(Probe.CaptivePortal, LoginResult.Rejected("Hesabınız kilitlendi.")))
        assertEquals(1, h.logins.size)
        assertEquals(setOf("a"), h.refused)
        assertTrue(h.locked.isEmpty()) // not the hard lock: the user may still press Bağlan
        h.now += 3_600_000
        assertEquals(StepResult.Stop(LoopStop.LOGIN_REFUSED), h.round(Probe.CaptivePortal))
        assertEquals(1, h.logins.size)
    }

    @Test fun aRefusalIsRecordedEvenWhenTheUserPausedMeanwhile() = runTest {
        val h = Harness().apply { selected = alice }
        h.probes += Probe.CaptivePortal
        h.loginResults += LoginResult.Rejected("")
        // Kes is pressed while the login request is in flight.
        val loop = ReconnectLoop(
            policy = ReconnectPolicy(), probe = { h.probes.removeFirst() }, profile = { alice },
            isLocked = { false }, lock = {}, blockAuto = { h.refused += it },
            login = { h.paused = true; LoginResult.Rejected("") },
            onLoggedIn = {}, isPaused = { h.paused }, clock = { h.now }, wallClock = { h.now },
            onSample = {}, onStatus = {},
        )
        assertEquals(StepResult.Stop(LoopStop.USER_PAUSED), loop.step())
        assertEquals(setOf("a"), h.refused)
    }

    @Test fun aLoginThatWasNotSentCountsAsNoFailure() = runTest {
        val h = Harness().apply { selected = alice }
        // The pre-flight check refuses (e.g. a race with a profile switch): no failure for the back-off.
        repeat(5) {
            h.round(Probe.CaptivePortal, LoginResult.Error(LoginSkipped("selected profile changed")))
            h.now += 120_000
        }
        assertEquals(5, h.logins.size)
        // Had these been failures the wait would have grown to 120 s+ already; the plain 60 s interval is enough.
        h.round(Probe.CaptivePortal, LoginResult.Success)
        assertEquals(6, h.logins.size)
    }

    @Test fun deviceLimitIsAnnouncedOncePerEpisode() = runTest {
        val h = Harness().apply { selected = alice }
        repeat(8) {
            h.probes += Probe.CaptivePortal
            h.loginResults += limit
            h.loop.step()
            h.now += 120_000
        }
        assertTrue(h.logins.size > 1)
        assertEquals(1, h.deviceLimitCount)
        assertEquals(0, h.loggedInCount)
    }

    @Test fun aNewEpisodeAfterBeingOnlineAnnouncesAgain() = runTest {
        val h = Harness().apply { selected = alice }
        h.round(Probe.CaptivePortal, limit)
        h.now += 120_000
        h.round(Probe.Online)
        h.now += 120_000
        h.round(Probe.CaptivePortal, limit)
        assertEquals(2, h.deviceLimitCount)
    }

    @Test fun aSuccessEndsTheEpisode() = runTest {
        val h = Harness().apply { selected = alice }
        h.round(Probe.CaptivePortal, limit)
        h.now += 120_000
        h.round(Probe.CaptivePortal, LoginResult.Success)
        h.now += 120_000
        h.round(Probe.CaptivePortal, limit)
        assertEquals(2, h.deviceLimitCount)
    }

    @Test fun anUnverifiedOnlineProbeIsAFailedSampleNotALatency() = runTest {
        val h = Harness().apply { selected = alice; probeCost = 5_000 }
        assertEquals(StepResult.Continue, h.round(Probe.OnlineUnverified))
        assertEquals(1, h.samples.size)
        assertNull(h.samples.single().latencyMs) // the ~5 s was a generate_204 timeout
        assertTrue(h.logins.isEmpty()) // and it is still "nothing to log in for"
        assertEquals(ServiceStatus.Connected(null), h.statuses.last())
    }

    @Test fun aProvenOnlineProbeKeepsItsLatency() = runTest {
        val h = Harness().apply { selected = alice; probeCost = 42 }
        h.round(Probe.Online)
        assertEquals(42L, h.samples.single().latencyMs)
    }

    @Test fun anUnverifiedOnlineProbeDoesNotEndADeviceLimitEpisode() = runTest {
        // It proves nothing about the episode: a swiped notice must not come back because of one odd probe.
        val h = Harness().apply { selected = alice }
        h.round(Probe.CaptivePortal, limit)
        h.now += 120_000
        h.round(Probe.OnlineUnverified)
        h.now += 120_000
        h.round(Probe.CaptivePortal, limit)
        assertEquals(1, h.deviceLimitCount)
    }
}
