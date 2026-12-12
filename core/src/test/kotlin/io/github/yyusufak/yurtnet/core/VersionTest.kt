package io.github.yyusufak.yurtnet.core

import org.junit.Assert.assertEquals
import org.junit.Test

class VersionTest {
    @Test fun numericNotLexical() {
        assertEquals(true, isNewer("v1.10.0", "1.9.2"))
        assertEquals(false, isNewer("1.9.2", "v1.10.0"))
    }

    @Test fun equalIsNotNewer() {
        assertEquals(false, isNewer("1.0.0", "1.0.0"))
        assertEquals(false, isNewer("v1.0.0", "1.0.0"))
    }

    @Test fun shorterRemoteIsNotNewer() {
        assertEquals(false, isNewer("1.0", "1.0.1"))
    }

    @Test fun missingSegmentsCountAsZero() {
        assertEquals(true, isNewer("1.0.1", "1.0"))
        assertEquals(false, isNewer("1.0", "1.0.0"))
        assertEquals(false, isNewer("1.0.0", "1.0"))
        assertEquals(true, isNewer("2", "1.9.9"))
    }

    @Test fun leadingVAndWhitespace() {
        assertEquals(true, isNewer(" V1.2.0 ", "v1.1.9"))
    }

    @Test fun garbageIsNeverNewer() {
        assertEquals(false, isNewer("", "1.0.0"))
        assertEquals(false, isNewer("abc", "1.0.0"))
        assertEquals(false, isNewer("1.0.0", "abc"))
        assertEquals(false, isNewer("v", "1.0.0"))
        assertEquals(false, isNewer("1..2", "1.0.0"))
        assertEquals(false, isNewer("1.2.", "1.0.0"))
        assertEquals(false, isNewer("1.-2", "1.0.0"))
        assertEquals(false, isNewer("2.0.0-beta", "1.0.0"))
        assertEquals(false, isNewer("99999999999999999999.0", "1.0.0"))
    }
}
