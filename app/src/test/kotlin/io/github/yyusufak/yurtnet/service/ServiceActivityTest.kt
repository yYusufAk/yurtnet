package io.github.yyusufak.yurtnet.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceActivityTest {
    @Test fun noStopWhenNothingRuns() {
        assertFalse(ServiceActivity().shouldSendStop())
    }

    @Test fun stopAfterPendingStartStillGoesOut() {
        val a = ServiceActivity()
        a.markStartRequested() // instance not created yet: the stop must still reach it
        assertTrue(a.shouldSendStop())
    }

    @Test fun stopWhileRunning() {
        val a = ServiceActivity()
        a.markCreated()
        assertTrue(a.shouldSendStop())
    }

    @Test fun noStopAfterDestroy() {
        val a = ServiceActivity()
        a.markStartRequested(); a.markCreated(); a.markDestroyed()
        assertFalse(a.shouldSendStop())
    }
}
