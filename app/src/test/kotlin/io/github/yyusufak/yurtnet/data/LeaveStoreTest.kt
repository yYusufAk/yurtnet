package io.github.yyusufak.yurtnet.data

import io.github.yyusufak.yurtnet.core.BizSession
import io.github.yyusufak.yurtnet.core.LeaveMode
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LeaveStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    /** Flips every byte; [broken] makes it refuse to decrypt, as after a lost key. */
    private class Flip : Crypto {
        var broken = false
        override fun encrypt(plain: ByteArray) = ByteArray(plain.size) { (plain[it].toInt() xor 0x5A).toByte() }
        override fun decrypt(blob: ByteArray): ByteArray = if (broken) error("no key") else encrypt(blob)
    }

    private val crypto = Flip()
    private val session by lazy { File(tmp.root, "s.bin") }
    private val places by lazy { File(tmp.root, "p.bin") }
    private fun store() = LeaveStore(session, places, crypto)
    private val home = LeaveProfile("1", "Ev", "77", "Örnek Mah.", "05550000000", "Aile ziyareti", LeaveMode.DAYS, 4)

    @Test fun bothSurviveARestart() = runTest {
        assertTrue(store().saveSession(BizSession("tok", 5L)))
        assertTrue(store().saveProfiles(listOf(home)))
        assertEquals(BizSession("tok", 5L), store().session())
        assertEquals(listOf(home), store().profiles())
        store().saveSession(BizSession("tok", null))
        assertNull(store().session()?.expiresAtMs)
    }

    @Test fun nothingReadableOnDisk() = runTest {
        store().saveSession(BizSession("secret-token", null))
        store().saveProfiles(listOf(home))
        assertFalse(session.readText(Charsets.ISO_8859_1).contains("secret-token"))
        assertFalse(places.readText(Charsets.ISO_8859_1).contains("05550000000"))
    }

    @Test fun signingOutKeepsThePlaces() = runTest {
        store().saveSession(BizSession("tok", null))
        store().saveProfiles(listOf(home))
        store().clearSession()
        assertNull(store().session())
        assertEquals(listOf(home), store().profiles())
    }

    @Test fun unreadableFilesAreNotACrashAndPlacesAreKeptAside() = runTest {
        store().saveSession(BizSession("tok", null))
        store().saveProfiles(listOf(home))
        val before = places.readBytes()
        crypto.broken = true
        assertNull(store().session())
        assertEquals(emptyList<LeaveProfile>(), store().profiles())
        assertTrue(store().saveProfiles(emptyList()))
        assertTrue(before.contentEquals(File(tmp.root, "p.bin.unreadable").readBytes()))
    }
}
