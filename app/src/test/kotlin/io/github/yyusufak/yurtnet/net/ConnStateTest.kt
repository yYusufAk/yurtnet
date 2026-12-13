package io.github.yyusufak.yurtnet.net

import io.github.yyusufak.yurtnet.core.Probe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConnStateTest {
    @Test fun probesMapToTheConnectionState() {
        assertEquals(ConnState.CONNECTED, Probe.Online.toConnState())
        assertEquals(ConnState.LOGIN_REQUIRED, Probe.CaptivePortal.toConnState())
        assertEquals(ConnState.NOT_ON_GSB, Probe.NoWifi.toConnState())
    }

    @Test fun anUnverifiedProbeLearnsNothing() {
        assertNull(Probe.OnlineUnverified.toConnState())
    }
}
