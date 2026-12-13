package io.github.yyusufak.yurtnet.core

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeedMathTest {
    @Test fun hundredMegabitsPerSecond() {
        assertEquals(100.0, mbps(12_500_000, 1_000_000_000), 1e-9)
    }

    @Test fun scalesWithTime() {
        assertEquals(50.0, mbps(12_500_000, 2_000_000_000), 1e-9)
        assertEquals(8.0, mbps(1_000_000, 1_000_000_000), 1e-9)
    }

    @Test fun nonPositiveDurationIsZeroNotInfinity() {
        assertEquals(0.0, mbps(1_000, 0), 0.0)
        assertEquals(0.0, mbps(1_000, -5), 0.0)
    }

    @Test fun medianOfOddAndEven() {
        assertEquals(20, medianMs(listOf(50, 10, 20)))
        assertEquals(25, medianMs(listOf(10, 20, 30, 40)))
        assertEquals(0, medianMs(emptyList()))
    }
}
