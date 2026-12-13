package io.github.yyusufak.yurtnet.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class ReconnectPolicyTest {
    private val sec = 1000L
    private val err = LoginResult.Error(IOException("boom"))

    @Test fun onlineWaits() {
        assertEquals(Action.Wait, ReconnectPolicy().next(Probe.Online, null, 0))
    }

    @Test fun captiveLogsIn() {
        assertEquals(Action.Login, ReconnectPolicy().next(Probe.CaptivePortal, null, 0))
    }

    @Test fun rateLimited() {
        val p = ReconnectPolicy()
        assertEquals(Action.Login, p.next(Probe.CaptivePortal, null, 0))
        assertEquals(Action.Wait, p.next(Probe.CaptivePortal, LoginResult.Success, 30 * sec))
        assertEquals(Action.Login, p.next(Probe.CaptivePortal, null, 61 * sec))
    }

    @Test fun rateLimitedExactBoundary() {
        val p = ReconnectPolicy()
        p.next(Probe.CaptivePortal, null, 0)
        assertEquals(Action.Wait, p.next(Probe.CaptivePortal, LoginResult.Success, 59_999))
        assertEquals(Action.Login, p.next(Probe.CaptivePortal, null, 60_000))
    }

    @Test fun wrongCredentialsStops() {
        val p = ReconnectPolicy()
        assertEquals(Action.Login, p.next(Probe.CaptivePortal, null, 0))
        val wrong = LoginResult.WrongCredentials("hatali")
        assertEquals(Action.Stop(StopReason.WRONG_CREDENTIALS), p.next(Probe.CaptivePortal, wrong, 30 * sec))
        // latched: never logs in again, no matter how long we wait
        assertEquals(Action.Stop(StopReason.WRONG_CREDENTIALS), p.next(Probe.CaptivePortal, null, 10_000 * sec))
    }

    @Test fun wrongCredentialsLatchSurvivesOtherProbes() {
        val p = ReconnectPolicy()
        p.next(Probe.CaptivePortal, null, 0)
        p.next(Probe.CaptivePortal, LoginResult.WrongCredentials("x"), sec)
        assertEquals(Action.Stop(StopReason.WRONG_CREDENTIALS), p.next(Probe.Online, null, 2 * sec))
    }

    @Test fun resetClearsWrongCredentialsLatch() {
        val p = ReconnectPolicy()
        p.next(Probe.CaptivePortal, null, 0)
        p.next(Probe.CaptivePortal, LoginResult.WrongCredentials("x"), sec)
        p.reset()
        assertEquals(Action.Login, p.next(Probe.CaptivePortal, null, 2 * sec))
    }

    @Test fun backsOffAfterFailures() {
        val p = ReconnectPolicy()
        var t = 0L
        assertEquals(Action.Login, p.next(Probe.CaptivePortal, null, t)) // attempt 1
        // wait (s) after the n-th consecutive error: 3rd error -> 60, then 120, 240, 480, capped at 600
        val waits = listOf(60, 60, 60, 120, 240, 480, 600, 600, 600)
        waits.forEachIndexed { i, w ->
            // report the error of the attempt made at t; we are still inside the wait window
            assertEquals("error ${i + 1}", Action.Wait, p.next(Probe.CaptivePortal, err, t))
            assertEquals("error ${i + 1} just before $w s", Action.Wait, p.next(Probe.CaptivePortal, null, t + w * sec - 1))
            t += w * sec
            assertEquals("error ${i + 1} at $w s", Action.Login, p.next(Probe.CaptivePortal, null, t))
        }
    }

    @Test fun successResetsBackoff() {
        val p = ReconnectPolicy()
        var t = 0L
        p.next(Probe.CaptivePortal, null, t)
        repeat(6) {
            p.next(Probe.CaptivePortal, err, t)
            t += 600 * sec
            assertEquals(Action.Login, p.next(Probe.CaptivePortal, null, t))
        }
        // this attempt succeeds, then the captive portal shows again: back to the plain 60 s interval
        assertEquals(Action.Wait, p.next(Probe.CaptivePortal, LoginResult.Success, t + 59 * sec))
        assertEquals(Action.Login, p.next(Probe.CaptivePortal, null, t + 60 * sec))
    }

    @Test fun rejectedStopsForGoodLikeAWrongPassword() {
        val p = ReconnectPolicy()
        p.next(Probe.CaptivePortal, null, 0)
        val rejected = LoginResult.Rejected("hesap kilitlendi")
        assertEquals(Action.Stop(StopReason.LOGIN_REFUSED), p.next(Probe.CaptivePortal, rejected, sec))
        // latched: neither time nor a captive probe brings a second attempt, until reset
        assertEquals(Action.Stop(StopReason.LOGIN_REFUSED), p.next(Probe.CaptivePortal, null, 10_000 * sec))
        p.reset()
        assertEquals(Action.Login, p.next(Probe.CaptivePortal, null, 10_001 * sec))
    }

    @Test fun restoreClearsTheRefusalLatch() {
        val p = ReconnectPolicy()
        p.next(Probe.CaptivePortal, null, 0)
        p.next(Probe.CaptivePortal, LoginResult.Rejected(""), sec)
        p.restore(null, 0)
        assertEquals(Action.Login, p.next(Probe.CaptivePortal, null, 2 * sec))
    }

    @Test fun deviceLimitBacksOffLikeAnErrorAndNeverStops() {
        val p = ReconnectPolicy()
        var t = 0L
        p.next(Probe.CaptivePortal, null, t)
        val limit = LoginResult.DeviceLimit(listOf(ActiveSession("13-12-2026 01:06:24", "02-00-00-00-00-01")))
        repeat(4) {
            val w = if (it < 3) 60 else 120 // the third failure in a row starts the back-off
            assertEquals(Action.Wait, p.next(Probe.CaptivePortal, limit, t + 1))
            t += w * sec
            assertEquals(Action.Login, p.next(Probe.CaptivePortal, null, t))
        }
    }

    @Test fun unverifiedOnlineWaitsAndClearsFailuresLikeOnline() {
        val p = ReconnectPolicy()
        p.next(Probe.CaptivePortal, null, 0)
        assertEquals(Action.Wait, p.next(Probe.OnlineUnverified, err, sec))
        // failures were cleared: the next attempt is only held back by the plain 60 s interval
        assertEquals(Action.Login, p.next(Probe.CaptivePortal, null, 61 * sec))
    }

    @Test fun noWifiStops() {
        assertEquals(Action.Stop(StopReason.LEFT_GSB), ReconnectPolicy().next(Probe.NoWifi, null, 0))
    }

    @Test fun staleResultWithoutAttemptIsIgnored() {
        val p = ReconnectPolicy()
        // no Login was ever returned, so a WrongCredentials here must not latch
        assertEquals(Action.Wait, p.next(Probe.Online, LoginResult.WrongCredentials("x"), 0))
        assertEquals(Action.Login, p.next(Probe.CaptivePortal, null, sec))
    }

    @Test fun resultIsConsumedOnce() {
        val p = ReconnectPolicy()
        p.next(Probe.CaptivePortal, null, 0)
        p.next(Probe.CaptivePortal, err, sec)
        // replaying the same error must not count again
        repeat(10) { p.next(Probe.CaptivePortal, err, 2 * sec) }
        assertEquals(Action.Login, p.next(Probe.CaptivePortal, null, 61 * sec))
    }

    @Test fun onlineClearsFailures() {
        val p = ReconnectPolicy()
        var now = 0L
        p.next(Probe.CaptivePortal, null, now)
        repeat(5) { now += 600 * sec; p.next(Probe.CaptivePortal, err, now) }
        // user logged in some other way; later the captive portal appears again
        p.next(Probe.Online, null, now + sec)
        assertEquals(Action.Login, p.next(Probe.CaptivePortal, null, now + 61 * sec))
        assertEquals(Action.Wait, p.next(Probe.CaptivePortal, LoginResult.Success, now + 100 * sec))
    }

    @Test fun restoredAttemptKeepsTheMinimumInterval() {
        val p = ReconnectPolicy()
        p.restore(lastAttemptAtMs = 100 * sec, consecutiveFailures = 0)
        assertEquals(Action.Wait, p.next(Probe.CaptivePortal, null, 130 * sec))
        assertEquals(Action.Login, p.next(Probe.CaptivePortal, null, 161 * sec))
    }

    @Test fun restoredFailuresBackOffLikeLiveOnes() {
        val p = ReconnectPolicy()
        p.restore(lastAttemptAtMs = 0, consecutiveFailures = 4)
        assertEquals(Action.Wait, p.next(Probe.CaptivePortal, null, 100 * sec))
        assertEquals(Action.Login, p.next(Probe.CaptivePortal, null, 121 * sec))
    }

    @Test fun restoreWithoutAnAttemptAllowsALoginAndReportsNothingPending() {
        val p = ReconnectPolicy()
        p.restore(null, 0)
        // no attempt is pending, so a stray result is ignored
        assertEquals(Action.Wait, p.next(Probe.Online, LoginResult.WrongCredentials("x"), 0))
        assertEquals(Action.Login, p.next(Probe.CaptivePortal, null, sec))
    }
}
