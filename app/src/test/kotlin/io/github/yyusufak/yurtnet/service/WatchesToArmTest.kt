package io.github.yyusufak.yurtnet.service

import org.junit.Assert.assertEquals
import org.junit.Test

/** A watch that matches a network already there would fire at once, and the work it starts arms again: an endless loop. */
class WatchesToArmTest {
    /** Android compares only the Intents: equal actions would make one registration replace the other. */
    @Test fun everyWatchHasItsOwnActionAndRequestCode() {
        assertEquals(Watch.entries.size, Watch.entries.map { it.action }.toSet().size)
        assertEquals(Watch.entries.size, Watch.entries.map { it.requestCode }.toSet().size)
    }

    @Test fun withoutWifiBothAreArmed() =
        assertEquals(setOf(Watch.JOIN, Watch.PORTAL), watchesToArm(wifiConnected = false, captive = false))

    @Test fun onAWifiThatIsOnlineOnlyThePortalIsWatched() =
        assertEquals(setOf(Watch.PORTAL), watchesToArm(wifiConnected = true, captive = false))

    @Test fun nothingThatWouldFireAtOnceIsArmedBehindAPortal() =
        assertEquals(emptySet<Watch>(), watchesToArm(wifiConnected = true, captive = true))
}
