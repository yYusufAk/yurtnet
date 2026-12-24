package io.github.yyusufak.yurtnet.ui.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundPermitsTest {
    @Test fun xiaomiNeedsBoth() {
        assertTrue(BackgroundPermits(autostart = true, batteryExempt = true).allSet)
        assertFalse(BackgroundPermits(autostart = false, batteryExempt = true).allSet)
        assertFalse(BackgroundPermits(autostart = true, batteryExempt = false).allSet)
    }

    @Test fun phonesWithoutAnAutostartSwitchNeedOnlyTheBatteryOne() {
        assertTrue(BackgroundPermits(autostart = null, batteryExempt = true).allSet)
        assertFalse(BackgroundPermits(autostart = null, batteryExempt = false).allSet)
    }
}
