package io.github.yyusufak.yurtnet.core

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    @Test fun duration() {
        assertEquals("2 sa 13 dk", formatDuration(7980))
        assertEquals("45 sn", formatDuration(45))
        assertEquals("9 sa 28 dk", formatDuration(34080))
        assertEquals("1 gün 2 sa", formatDuration(93600))
    }

    @Test fun durationEdgeCases() {
        assertEquals("2 sa", formatDuration(7230))
        assertEquals("1 sa", formatDuration(3605))
        assertEquals("0 sn", formatDuration(0))
        assertEquals("1 dk", formatDuration(60))
    }

    @Test fun megabytesBoundary() {
        assertEquals("1,0 GB", formatMegabytes(1023.96))
        assertEquals("1,0 GB", formatMegabytes(1024.0))
    }

    @Test fun megabytes() {
        assertEquals("422 MB", formatMegabytes(422.0))
        assertEquals("1,8 GB", formatMegabytes(1871.0))
        assertEquals("23,7 GB", formatMegabytes(24280.82))
    }
}
