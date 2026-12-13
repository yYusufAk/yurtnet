package io.github.yyusufak.yurtnet.service

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GsbWaitTest {

    @Test fun detectedAtOnceReturnsWithoutWaiting() = runTest {
        assertEquals("gsb", awaitGsbNetwork({ "gsb" }, wifiConnected = { true }))
        assertEquals(0L, currentTime)
    }

    @Test fun aMissThenAHitKeepsTheServiceAlive() = runTest {
        val answers = ArrayDeque(listOf<String?>(null, null, "gsb"))
        val found = awaitGsbNetwork({ answers.removeFirst() }, wifiConnected = { true })
        assertEquals("gsb", found)
        assertEquals(60_000L, currentTime) // re-detected on the normal 30 s cadence
    }

    @Test fun noWifiAtAllEndsAtOnce() = runTest {
        var detects = 0
        val found = awaitGsbNetwork<String>({ detects++; null }, wifiConnected = { false })
        assertNull(found)
        assertEquals(1, detects)
        assertEquals(0L, currentTime)
    }

    @Test fun wifiLostWhileWaitingEnds() = runTest {
        var connected = true
        var detects = 0
        val found = awaitGsbNetwork<String>({ if (++detects == 2) connected = false; null }, wifiConnected = { connected })
        assertNull(found)
        assertEquals(2, detects)
    }

    @Test fun aNonGsbWifiIsGivenUpAfterTheMissLimit() = runTest {
        var detects = 0
        val found = awaitGsbNetwork<String>({ detects++; null }, wifiConnected = { true }, missLimit = 20)
        assertNull(found)
        assertEquals(20, detects)
        assertEquals(19 * 30_000L, currentTime) // about 10 minutes
    }

    @Test fun kesWhileWaitingEnds() = runTest {
        var paused = false
        var detects = 0
        val found = awaitGsbNetwork<String>({ if (++detects == 3) paused = true; null }, wifiConnected = { true }, isPaused = { paused })
        assertNull(found)
        assertEquals(3, detects)
    }
}
