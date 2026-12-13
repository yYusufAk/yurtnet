package io.github.yyusufak.yurtnet.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SingleRunTest {
    @Test fun replaceWaitsForTheOldRunsNonCancellableSection() = runTest {
        val run = SingleRun(CoroutineScope(StandardTestDispatcher(testScheduler)))
        val log = mutableListOf<String>()
        run.startIfIdle {
            log += "old:start"
            withContext(NonCancellable) { // the in-flight login with its pending marker
                delay(1_000)
                log += "old:login-recorded"
            }
            yield() // cancellation takes effect here
            log += "old:after" // never reached
        }
        runCurrent()
        run.replace { log += "new:start" }
        advanceTimeBy(500)
        runCurrent()
        assertEquals(listOf("old:start"), log) // new run must not have started: marker still live
        advanceUntilIdle()
        assertEquals(listOf("old:start", "old:login-recorded", "new:start"), log)
    }

    @Test fun startIfIdleAlsoWaitsForACancelledButStillFinishingRun() = runTest {
        val run = SingleRun(CoroutineScope(StandardTestDispatcher(testScheduler)))
        val log = mutableListOf<String>()
        run.startIfIdle {
            withContext(NonCancellable) { // login in flight, marker live
                delay(1_000)
                log += "old:login-recorded"
            }
        }
        runCurrent()
        run.cancel()
        runCurrent()
        assertFalse(run.isActive) // cancelled: an isActive check alone would call this idle
        run.startIfIdle { log += "new:start" }
        advanceTimeBy(500)
        runCurrent()
        assertTrue(log.isEmpty()) // new run must wait for the old one's non-cancellable section
        advanceUntilIdle()
        assertEquals(listOf("old:login-recorded", "new:start"), log)
    }

    @Test fun startIfIdleDoesNotStartASecondLoop() = runTest {
        val run = SingleRun(CoroutineScope(StandardTestDispatcher(testScheduler)))
        var starts = 0
        run.startIfIdle { starts++; delay(10_000) }
        runCurrent()
        assertTrue(run.isActive)
        run.startIfIdle { starts++ }
        runCurrent()
        assertEquals(1, starts)
    }

    @Test fun replaceWithNothingRunningJustStarts() = runTest {
        val run = SingleRun(CoroutineScope(StandardTestDispatcher(testScheduler)))
        var started = false
        assertFalse(run.isActive)
        run.replace { started = true }
        advanceUntilIdle()
        assertTrue(started)
    }
}
