package io.github.yyusufak.yurtnet.net

import io.github.yyusufak.yurtnet.core.ActiveSession
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.core.Probe
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ProbeDecisionTest {
    private val loggedIn = PortalState.LoggedIn("Ali", emptyList())

    private suspend fun decide(code: Int?, state: PortalState, asked: BooleanArray = BooleanArray(1)): Probe =
        decideProbe(code) { asked[0] = true; state }

    @Test fun `204 is online without asking the portal`() = runTest {
        val asked = BooleanArray(1)
        assertEquals(Probe.Online, decide(204, PortalState.LoginRequired, asked))
        assertFalse(asked[0])
    }

    @Test fun `redirect with login page is captive portal`() = runTest {
        assertEquals(Probe.CaptivePortal, decide(302, PortalState.LoginRequired))
    }

    @Test fun `non 204 with login page is captive portal`() = runTest {
        assertEquals(Probe.CaptivePortal, decide(200, PortalState.LoginRequired))
    }

    @Test fun `io failure with login page is captive portal`() = runTest {
        assertEquals(Probe.CaptivePortal, decide(null, PortalState.LoginRequired))
    }

    @Test fun `logged in portal means online`() = runTest {
        assertEquals(Probe.OnlineUnverified, decide(302, loggedIn))
        assertEquals(Probe.OnlineUnverified, decide(null, loggedIn))
    }

    @Test fun `unreachable portal never triggers a login`() = runTest {
        assertEquals(Probe.OnlineUnverified, decide(302, PortalState.Unreachable("x")))
        assertEquals(Probe.OnlineUnverified, decide(null, PortalState.Unreachable("x")))
    }

    @Test fun `unknown portal state never triggers a login`() = runTest {
        assertEquals(Probe.OnlineUnverified, decide(302, PortalState.Unknown("x")))
        assertEquals(Probe.OnlineUnverified, decide(null, PortalState.Unknown("x")))
    }

    @Test fun `device limit page is not online and not a credential problem`() = runTest {
        val limit = PortalState.DeviceLimit(listOf(ActiveSession("13-12-2026 01:06:24", "02-00-00-00-00-01")))
        // Captive: the login path runs, where ReconnectLogin answers DeviceLimit without sending credentials.
        assertEquals(Probe.CaptivePortal, decide(302, limit))
        assertEquals(Probe.CaptivePortal, decide(null, limit))
        assertEquals(Probe.Online, decide(204, limit))
    }
}
