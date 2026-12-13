package io.github.yyusufak.yurtnet.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReconnectTriggerTest {
    private class Rig(scope: TestScope, var enabled: Boolean = true) {
        var starts = 0
        var stops = 0
        val trigger = ReconnectTrigger(
            { enabled }, { starts++ }, { stops++ }, CoroutineScope(StandardTestDispatcher(scope.testScheduler)),
        )
    }

    @Test fun gsbSeenStartsWhenEnabled() = runTest {
        val r = Rig(this)
        r.trigger.onGsbSeen()
        advanceUntilIdle()
        assertEquals(1, r.starts)
    }

    @Test fun settingOffNeverStarts() = runTest {
        val r = Rig(this, enabled = false)
        r.trigger.onGsbSeen()
        r.trigger.onUserConnect()
        advanceUntilIdle()
        assertEquals(0, r.starts)
    }

    @Test fun afterKesPassiveSightingsDoNotRestartButConnectDoes() = runTest {
        val r = Rig(this)
        r.trigger.onUserDisconnect()
        assertEquals(1, r.stops)
        assertTrue(r.trigger.userPaused)
        // Stale-cache refresh, forced refresh after a profile removal, start probe: all passive.
        r.trigger.onGsbSeen(); r.trigger.onGsbSeen()
        advanceUntilIdle()
        assertEquals(0, r.starts)
        assertTrue(r.trigger.userPaused)
        r.trigger.onUserConnect()
        advanceUntilIdle()
        assertFalse(r.trigger.userPaused)
        assertEquals(1, r.starts)
    }

    @Test fun disconnectBeforeAPendingStartCancelsIt() = runTest {
        val r = Rig(this)
        r.trigger.onGsbSeen() // start is queued but has not run yet
        r.trigger.onUserDisconnect()
        advanceUntilIdle()
        assertEquals(0, r.starts)
    }

    @Test fun startsAreRepeatedOnEveryConfirmation() = runTest {
        // The service itself ignores a second start while running; the trigger does not track it.
        val r = Rig(this)
        r.trigger.onGsbSeen(); r.trigger.onUserConnect()
        advanceUntilIdle()
        assertEquals(2, r.starts)
    }
}
