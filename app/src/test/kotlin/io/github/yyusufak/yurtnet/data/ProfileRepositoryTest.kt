package io.github.yyusufak.yurtnet.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.yyusufak.yurtnet.core.PackageType
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.core.QuotaPackage
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.Cookie
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Reversible, non-identity fake: reverses bytes and prepends a marker. */
private class FakeCrypto : Crypto {
    override fun encrypt(plain: ByteArray) = byteArrayOf(0x7F) + plain.reversedArray()
    override fun decrypt(blob: ByteArray): ByteArray {
        require(blob.isNotEmpty() && blob[0] == 0x7F.toByte()) { "bad blob" }
        return blob.copyOfRange(1, blob.size).reversedArray()
    }
}

private class ThrowingCrypto : Crypto {
    override fun encrypt(plain: ByteArray) = FakeCrypto().encrypt(plain)
    override fun decrypt(blob: ByteArray): ByteArray = throw java.security.ProviderException("keystore not ready")
}

class ProfileRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun repo(file: File = File(tmp.root, "profiles.bin")) = ProfileRepository(file, FakeCrypto())

    @Test fun addRejectsInvalidTc() = runTest {
        val r = repo()
        for (bad in listOf("1234567890", "123456789012", "1234567890a", "", "١٢٣٤٥٦٧٨٩٠١")) {
            val res = r.add("ev", bad, "pw")
            assertTrue("should fail: $bad", res.isFailure)
            assertEquals("TC number must have 11 digits", res.exceptionOrNull()?.message)
        }
        assertTrue(r.profiles.value.isEmpty())
    }

    @Test fun addRejectsBlankPassword() = runTest {
        val res = repo().add("ev", "12345678901", "  ")
        assertTrue(res.isFailure)
        assertEquals("Password is blank", res.exceptionOrNull()?.message)
    }

    @Test fun roundTripsThroughCrypto() = runTest {
        val file = File(tmp.root, "profiles.bin")
        val r = repo(file)
        val p = r.add("Ev", "12345678901", "gizli-şifre").getOrThrow()
        val r2 = repo(file)
        assertEquals(listOf(p), r2.profiles.value)
        assertEquals(p.id, r2.selectedId.value)
        val raw = String(file.readBytes(), Charsets.ISO_8859_1)
        assertFalse(raw.contains("12345678901"))
        assertFalse(raw.contains("gizli"))
        assertFalse(String(file.readBytes(), Charsets.UTF_8).contains("12345678901"))
    }

    @Test fun selectAndRemoveKeepSelectionValid() = runTest {
        val file = File(tmp.root, "profiles.bin")
        val r = repo(file)
        val a = r.add("A", "11111111111", "a").getOrThrow()
        val b = r.add("B", "22222222222", "b").getOrThrow()
        assertEquals(a.id, r.selectedId.value)
        r.select(b.id)
        assertEquals(b.id, r.selectedId.value)
        r.select("nonexistent")
        assertEquals(b.id, r.selectedId.value)
        r.remove(b.id) // the selected one: nothing is selected afterwards, not the next profile
        assertNull(r.selectedId.value)
        assertNull(repo(file).selectedId.value)
        assertEquals(listOf(a.id), repo(file).profiles.value.map { it.id })
        r.select(a.id)
        r.remove(a.id)
        assertNull(r.selectedId.value)
        assertTrue(repo(file).profiles.value.isEmpty())
    }

    @Test fun updateChangesAliasAndPasswordButNotTcOrSelection() = runTest {
        val file = File(tmp.root, "profiles.bin")
        val r = repo(file)
        val a = r.add("A", "11111111111", "old").getOrThrow()
        val b = r.add("B", "22222222222", "b").getOrThrow()
        r.select(b.id)
        assertTrue(r.update(a.id, "  Yurt  ", "yeni-şifre"))
        val edited = r.profiles.value.first { it.id == a.id }
        assertEquals(Profile(a.id, "Yurt", "11111111111", "yeni-şifre"), edited)
        assertEquals(b, r.profiles.value.first { it.id == b.id })
        assertEquals(b.id, r.selectedId.value)
        // Persisted, encrypted.
        val again = repo(file)
        assertEquals(edited, again.profiles.value.first { it.id == a.id })
        assertFalse(String(file.readBytes(), Charsets.ISO_8859_1).contains("yeni"))
    }

    @Test fun updateRejectsBlankPasswordAndUnknownId() = runTest {
        val r = repo()
        val a = r.add("A", "11111111111", "old").getOrThrow()
        assertFalse(r.update(a.id, "X", "   "))
        assertFalse(r.update("nope", "X", "pw"))
        assertEquals(a, r.profiles.value.single())
    }

    @Test fun updateKeepsOldStateWhenSaveFails() = runTest {
        val file = File(tmp.root, "profiles.bin")
        val failing = object : Crypto {
            var fail = false
            override fun encrypt(plain: ByteArray) = if (fail) error("keystore") else FakeCrypto().encrypt(plain)
            override fun decrypt(blob: ByteArray) = FakeCrypto().decrypt(blob)
        }
        val r = ProfileRepository(file, failing)
        val a = r.add("A", "11111111111", "old").getOrThrow()
        failing.fail = true
        assertFalse(r.update(a.id, "X", "new"))
        assertEquals(a, r.profiles.value.single())
    }

    @Test fun corruptFileStartsEmpty() = runTest {
        val file = File(tmp.root, "profiles.bin")
        file.writeBytes(byteArrayOf(1, 2, 3))
        val r = repo(file)
        assertTrue(r.profiles.value.isEmpty())
        assertNull(r.selectedId.value)
        r.add("A", "11111111111", "a").getOrThrow()
        assertEquals(1, repo(file).profiles.value.size)
    }

    @Test fun unreadableFileIsKeptAsideAndFlagged() = runTest {
        val file = File(tmp.root, "profiles.bin")
        val original = byteArrayOf(9, 8, 7, 6)
        file.writeBytes(original)
        val r = ProfileRepository(file, ThrowingCrypto())
        assertTrue(r.profiles.value.isEmpty())
        assertTrue(r.loadFailed.value)
        assertArrayEquals(original, file.readBytes())
        r.add("A", "11111111111", "a").getOrThrow()
        val aside = File(tmp.root, "profiles.bin.unreadable")
        assertArrayEquals(original, aside.readBytes())
        // a later failure must not replace the first aside file
        val newer = file.readBytes()
        r.add("B", "22222222222", "b").getOrThrow()
        assertArrayEquals(original, aside.readBytes())
        file.writeBytes(byteArrayOf(5, 5))
        val r2 = ProfileRepository(file, ThrowingCrypto())
        r2.add("C", "33333333333", "c").getOrThrow()
        assertArrayEquals(original, aside.readBytes())
        assertTrue(newer.isNotEmpty())
    }

    @Test fun missingFileIsNotALoadFailure() {
        val r = repo()
        assertFalse(r.loadFailed.value)
        assertFalse(File(tmp.root, "profiles.bin.unreadable").exists())
    }

    @Test fun staleAfterFiveMinutes() {
        val c = StateCache(PreferenceDataStoreFactory.create { File(tmp.root, "s.preferences_pb") })
        assertFalse(c.isStale(0, 299_999))
        assertFalse(c.isStale(0, 300_000))
        assertTrue(c.isStale(0, 300_001))
    }

    @Test fun stateCacheRoundTrips() = runTest {
        val file = File(tmp.root, "c.preferences_pb")
        val c = StateCache(PreferenceDataStoreFactory.create(scope = backgroundScope) { file })
        assertNull(c.last().first())
        val state = PortalState.LoggedIn(
            "Ali Veli",
            listOf(
                QuotaPackage(PackageType.TOTAL, 30720.0, 1234.5, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), 86_400),
                QuotaPackage(PackageType.SOCIAL_MEDIA, 5120.0, 5000.0, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), 0),
            ),
        )
        c.save(state, 42L)
        val (s, at) = c.last().first()!!
        assertEquals(state, s)
        assertEquals(42L, at)
    }

    @Test fun prefsCookieStoreRoundTrips() {
        val prefs = FakePrefs()
        val store = PrefsCookieStore(prefs)
        assertTrue(store.load().isEmpty())
        val c = Cookie.Builder().name("JSESSIONID").value("abc").domain("wifi.gsb.gov.tr")
            .path("/").secure().httpOnly().expiresAt(System.currentTimeMillis() + 3_600_000).build()
        val host = Cookie.Builder().name("BIGipServerX").value("v").hostOnlyDomain("wifi.gsb.gov.tr")
            .path("/").expiresAt(System.currentTimeMillis() + 3_600_000).build()
        store.save(listOf(c, host))
        val loaded = PrefsCookieStore(prefs).load()
        assertEquals(listOf(c, host), loaded)
    }

    @Test fun addFailuresAreTyped() = runTest {
        val r = repo()
        assertTrue(r.add("x", "123", "pw").exceptionOrNull() is ProfileException.InvalidTc)
        assertTrue(r.add("x", "12345678901", " ").exceptionOrNull() is ProfileException.BlankPassword)
    }

    @Test fun selectAndRemoveReportResult() = runTest {
        val r = repo()
        val a = r.add("a", "12345678901", "p").getOrThrow()
        val b = r.add("b", "12345678902", "p").getOrThrow()
        assertTrue(r.select(b.id))
        assertTrue(r.select(b.id)) // already selected
        assertFalse(r.select("nonexistent"))
        assertTrue(r.remove("nonexistent"))
        assertTrue(r.remove(a.id))
    }

    @Test fun writeFailureIsReportedNotSwallowed() = runTest {
        var failWrites = false
        val crypto = object : Crypto {
            override fun encrypt(plain: ByteArray) = if (failWrites) error("keystore") else FakeCrypto().encrypt(plain)
            override fun decrypt(blob: ByteArray) = FakeCrypto().decrypt(blob)
        }
        val r = ProfileRepository(File(tmp.root, "p.bin"), crypto)
        val a = r.add("a", "12345678901", "p").getOrThrow()
        val b = r.add("b", "12345678902", "p").getOrThrow()
        failWrites = true
        assertFalse(r.select(b.id))
        assertEquals(a.id, r.selectedId.value)
        assertFalse(r.remove(a.id))
        assertEquals(2, r.profiles.value.size)
        assertTrue(r.add("c", "12345678903", "p").exceptionOrNull() is ProfileException.SaveFailed)
    }
}
