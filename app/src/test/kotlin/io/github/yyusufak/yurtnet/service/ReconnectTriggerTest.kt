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

    /** A trigger wired to a persisted pause flag, like the closed-app login reads it. */
    private class PersistRig(scope: TestScope, var stored: Boolean = false) {
        var starts = 0
        var failWrites = false
        val writes = mutableListOf<Boolean>()
        val trigger = ReconnectTrigger(
            autoReconnect = { true },
            start = { starts++ },
            stop = {},
            scope = CoroutineScope(StandardTestDispatcher(scope.testScheduler)),
            persistPause = { if (failWrites) error("disk"); writes += it; stored = it },
            persistedPause = { stored },
        )
    }

    @Test fun kesIsPersistedAndConnectClearsIt() = runTest {
        val r = PersistRig(this)
        r.trigger.onUserDisconnect()
        advanceUntilIdle()
        assertTrue(r.stored)
        r.trigger.onUserConnect()
        advanceUntilIdle()
        assertFalse(r.stored)
        assertEquals(1, r.starts)
    }

    @Test fun quickKesThenConnectEndsUnpaused() = runTest {
        val r = PersistRig(this)
        r.trigger.onUserDisconnect()
        r.trigger.onUserConnect() // both writes are queued, neither has run
        advanceUntilIdle()
        assertFalse(r.stored) // every write stores the latest in-memory value, so the order cannot matter
    }

    @Test fun aFailingWriteDoesNotBreakTheTrigger() = runTest {
        val r = PersistRig(this)
        r.failWrites = true
        r.trigger.onUserDisconnect()
        advanceUntilIdle()
        assertTrue(r.trigger.userPaused)
    }

    @Test fun passiveSightingRespectsAPauseFromAnEarlierProcess() = runTest {
        // Kes in a previous process, then the app is opened while not on GSB and later joins it.
        val r = PersistRig(this, stored = true)
        r.trigger.onGsbSeen()
        advanceUntilIdle()
        assertEquals(0, r.starts)
        assertTrue(r.trigger.userPaused)
        r.trigger.onUserConnect()
        advanceUntilIdle()
        assertEquals(1, r.starts)
        assertFalse(r.stored)
    }

    @Test fun anUnreadablePauseFlagDoesNotBlockTheInProcessBehaviour() = runTest {
        val r = PersistRig(this)
        val t = ReconnectTrigger(
            { true }, { r.starts++ }, {}, CoroutineScope(StandardTestDispatcher(testScheduler)),
            persistedPause = { error("disk") },
        )
        t.onGsbSeen()
        advanceUntilIdle()
        assertEquals(1, r.starts)
    }

    @Test fun kesThenANewProcessOpenedOnGsbDoesNotStartAnything() = runTest {
        // Process 1: Kes. Process 2 (fresh trigger, same store): the app is opened on GSB, which is passive.
        val first = PersistRig(this)
        first.trigger.onUserDisconnect()
        advanceUntilIdle()
        val second = PersistRig(this, stored = first.stored)
        second.trigger.onGsbSeen() // what MainActivity's cold start calls
        advanceUntilIdle()
        assertEquals(0, second.starts)
        assertTrue(second.trigger.isPausedNow()) // so the service's own start check refuses as well
        assertTrue(second.stored) // opening the app did not lift it
    }

    @Test fun isPausedNowIsFalseWithoutAStoredPauseAndTrueWithOne() = runTest {
        assertFalse(PersistRig(this).trigger.isPausedNow())
        assertTrue(PersistRig(this, stored = true).trigger.isPausedNow())
    }

    @Test fun anUnreadableFlagCountsAsPausedOnlyWhenAskedTo() = runTest {
        val t = ReconnectTrigger(
            { true }, {}, {}, CoroutineScope(StandardTestDispatcher(testScheduler)),
            persistedPause = { error("disk") },
        )
        assertFalse(t.isPausedNow())
        assertTrue(t.isPausedNow(unreadableMeansPaused = true))
    }

    @Test fun aUserActionBeatsAStoredPause() = runTest {
        val r = PersistRig(this, stored = true)
        r.trigger.onUserConnect()
        assertFalse(r.trigger.isPausedNow()) // before the write even ran
        advanceUntilIdle()
        assertFalse(r.stored)
    }
}
