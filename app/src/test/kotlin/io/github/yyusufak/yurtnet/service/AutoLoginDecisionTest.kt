package io.github.yyusufak.yurtnet.service

import io.github.yyusufak.yurtnet.core.Probe
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoLoginDecisionTest {
    private class Rig(
        val settingOn: Boolean = true,
        val paused: Boolean = false,
        val locked: Boolean = false,
        val onGsb: Boolean = true,
        val probe: Probe = Probe.CaptivePortal,
    ) {
        var gsbChecks = 0
        var probes = 0

        suspend fun decide() = AutoLoginDecision.decide(
            settingOn = settingOn,
            paused = paused,
            locked = locked,
            isGsb = { gsbChecks++; onGsb },
            probe = { probes++; probe },
        )
    }

    @Test fun lockedDoesNothing() = runTest {
        val r = Rig(locked = true)
        assertEquals(AutoLoginAction.Nothing, r.decide())
        assertEquals(0, r.probes) // a locked profile is never even probed for
    }

    @Test fun settingOffDoesNothing() = runTest {
        val r = Rig(settingOn = false)
        assertEquals(AutoLoginAction.Nothing, r.decide())
        assertEquals(0, r.gsbChecks)
        assertEquals(0, r.probes)
    }

    @Test fun pausedDoesNothing() = runTest {
        // The user pressed Kes: no login (and no watch) until they connect on purpose.
        val r = Rig(paused = true)
        assertEquals(AutoLoginAction.Nothing, r.decide())
        assertEquals(0, r.gsbChecks)
        assertEquals(0, r.probes)
    }

    @Test fun notGsbDoesNothing() = runTest {
        val r = Rig(onGsb = false)
        assertEquals(AutoLoginAction.Nothing, r.decide())
        assertEquals(0, r.probes) // another Wi-Fi: never probe it
    }

    @Test fun captiveLogsIn() = runTest {
        assertEquals(AutoLoginAction.LogIn, Rig(probe = Probe.CaptivePortal).decide())
    }

    @Test fun onlineStartsWatchOnly() = runTest {
        assertEquals(AutoLoginAction.StartWatch, Rig(probe = Probe.Online).decide())
    }

    @Test fun unverifiedOnlineAlsoStartsWatchOnly() = runTest {
        assertEquals(AutoLoginAction.StartWatch, Rig(probe = Probe.OnlineUnverified).decide())
    }

    @Test fun noWifiDoesNothing() = runTest {
        // The network went away between the GSB check and the probe.
        assertEquals(AutoLoginAction.Nothing, Rig(probe = Probe.NoWifi).decide())
    }
}
