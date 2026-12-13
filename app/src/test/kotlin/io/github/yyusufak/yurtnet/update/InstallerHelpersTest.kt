package io.github.yyusufak.yurtnet.update

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class InstallerHelpersTest {
    private val data = ByteArray(200_000) { (it % 253).toByte() }
    private val hex = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

    @Test fun copyPassesTheBytesWhenTheDigestMatches() {
        val out = ByteArrayOutputStream()
        copyVerified(ByteArrayInputStream(data), out, hex.uppercase())
        assertTrue(data.contentEquals(out.toByteArray()))
    }

    @Test fun copyThrowsRejectedOnMismatch() {
        try {
            copyVerified(ByteArrayInputStream(data), ByteArrayOutputStream(), "0".repeat(64))
            fail("expected UpdateRejectedException")
        } catch (e: UpdateRejectedException) {
            // expected
        }
    }

    @Test fun onlyANewerBuildOfThisPackageIsAnUpdate() {
        val us = "io.github.yyusufak.yurtnet"
        assertTrue(isUpdateOf(us, 2, us, 1))
        assertFalse(isUpdateOf(us, 1, us, 1))
        assertFalse(isUpdateOf(us, 1, us, 2))
        assertFalse(isUpdateOf("com.evil", 99, us, 1))
        assertFalse(isUpdateOf(null, 99, us, 1))
        assertEquals(false, isUpdateOf("", 99, us, 1))
    }
}
