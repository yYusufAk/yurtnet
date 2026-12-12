package io.github.yyusufak.yurtnet.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeystoreCryptoTest {
    private val crypto = KeystoreCrypto("yurtnet_profiles_test")

    @Test fun keystoreRoundTrip() {
        val plain = "12345678901:şifre".toByteArray()
        val a = crypto.encrypt(plain)
        val b = crypto.encrypt(plain)
        assertArrayEquals(plain, crypto.decrypt(a))
        assertArrayEquals(plain, crypto.decrypt(b))
        assertFalse("IV must differ between encryptions", a.contentEquals(b))
        assertFalse(String(a, Charsets.ISO_8859_1).contains("12345678901"))
    }

    @Test fun tamperedBlobFails() {
        val blob = crypto.encrypt("x".toByteArray())
        blob[blob.size - 1] = (blob[blob.size - 1].toInt() xor 1).toByte()
        val failed = runCatching { crypto.decrypt(blob) }.isFailure
        assertTrue(failed)
    }
}
