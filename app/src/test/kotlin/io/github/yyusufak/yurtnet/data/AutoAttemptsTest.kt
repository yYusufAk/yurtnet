package io.github.yyusufak.yurtnet.data

import io.github.yyusufak.yurtnet.core.Action
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.Probe
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoAttemptsTest {
    private val err = LoginResult.Error(IOException("x"))
    private val sec = 1000L

    @Test fun storePersistsAndClears() = runTest {
        val store = MemoryDataStore()
        val a = AutoAttempts(store)
        assertEquals(AutoAttempt.NONE, a.get())
        a.set(AutoAttempt(5_000, 2))
        assertEquals(AutoAttempt(5_000, 2), AutoAttempts(store).get())
        a.clear()
        assertEquals(AutoAttempt.NONE, a.get())
    }

    @Test fun outcomesCountFailuresInARowAndSuccessResets() {
        var a = AutoAttempt.NONE
        a = a.after(err, 1); assertEquals(AutoAttempt(1, 1), a)
        a = a.after(LoginResult.Rejected("quota"), 2); assertEquals(2, a.failures)
        a = a.after(LoginResult.DeviceLimit(emptyList()), 2); assertEquals(AutoAttempt(2, 3), a)
        a = a.after(LoginResult.WrongCredentials("x"), 3); assertEquals(3, a.failures) // locked, not back-off
        a = a.after(LoginResult.Success, 4); assertEquals(AutoAttempt(4, 0), a)
    }

    @Test fun gaveUpAfterMaxFailures() {
        assertFalse(AutoAttempt(0, 2).gaveUp())
        assertTrue(AutoAttempt(0, 3).gaveUp())
    }

    @Test fun aRecentAttemptHoldsBackTheNextOneForTheMinimumInterval() {
        val wall = 1_000_000L
        val a = AutoAttempt(wall - 10 * sec, 0)
        assertEquals(Action.Wait, a.policy(wall, wall).next(Probe.CaptivePortal, null, wall))
        assertEquals(Action.Login, a.policy(wall + 51 * sec, wall + 51 * sec).next(Probe.CaptivePortal, null, wall + 51 * sec))
    }

    @Test fun theSeededPolicyWorksInAnotherClockThanTheStoredWallTime() {
        // The service counts in elapsedRealtime: "now" there is 40_000 while the wall clock says 1_000_000.
        val a = AutoAttempt(1_000_000 - 20 * sec, 0)
        val p = a.policy(now = 40 * sec, wallNow = 1_000_000)
        assertEquals(Action.Wait, p.next(Probe.CaptivePortal, null, 40 * sec)) // 20 s since the last one
        assertEquals(Action.Login, p.next(Probe.CaptivePortal, null, 81 * sec)) // 61 s after the stored attempt
    }

    @Test fun failuresBeyondTheCapBackOffExponentially() {
        val wall = 5_000_000L
        val a = AutoAttempt(wall - 100 * sec, 4) // 4th failure: wait 120 s
        assertEquals(Action.Wait, a.policy(wall, wall).next(Probe.CaptivePortal, null, wall))
        assertEquals(Action.Login, a.policy(wall + 25 * sec, wall + 25 * sec).next(Probe.CaptivePortal, null, wall + 25 * sec))
    }

    @Test fun aStoredTimeInTheFutureNeverBlocks() {
        val wall = 1_000_000L
        val a = AutoAttempt(wall + 3_600_000, 0) // the clock was set back
        assertEquals(Action.Login, a.policy(wall, wall).next(Probe.CaptivePortal, null, wall))
    }
}
