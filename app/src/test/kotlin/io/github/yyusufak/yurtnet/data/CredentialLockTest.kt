package io.github.yyusufak.yurtnet.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CredentialLockTest {
    @Test fun nothingLockedByDefault() = runTest {
        assertFalse(CredentialLock(MemoryDataStore()).isLocked("a"))
    }

    @Test fun lockIsPerProfileAndClears() = runTest {
        val lock = CredentialLock(MemoryDataStore())
        lock.lock("a")
        assertTrue(lock.isLocked("a"))
        assertFalse(lock.isLocked("b"))
        lock.lock("b")
        lock.clear("a")
        assertFalse(lock.isLocked("a"))
        assertEquals(setOf("b"), lock.lockedIds.first())
        lock.clear("zzz") // unknown id: no-op
        assertEquals(setOf("b"), lock.lockedIds.first())
    }

    @Test fun aRefusedLoginBlocksOnlyTheAutomaticPathsAndClearsWithTheLock() = runTest {
        val lock = CredentialLock(MemoryDataStore())
        lock.blockAuto("a")
        assertFalse(lock.isLocked("a")) // the user (Bağlan, widget) may still try
        assertTrue(lock.isRefused("a"))
        assertTrue(lock.isAutoBlocked("a"))
        assertFalse(lock.isAutoBlocked("b"))
        assertEquals(emptySet<String>(), lock.lockedIds.first()) // no wrong-password banner for it
        lock.lock("b")
        assertTrue(lock.isAutoBlocked("b"))
        assertFalse(lock.isRefused("b"))
        lock.clear("a") // a successful login, a password edit or a removal
        assertFalse(lock.isAutoBlocked("a"))
        assertTrue(lock.isAutoBlocked("b"))
    }

    @Test fun pendingAutoLoginMarker() = runTest {
        val lock = CredentialLock(MemoryDataStore())
        assertEquals(null, lock.pendingAutoLogin())
        lock.setPendingAutoLogin("a")
        assertEquals("a", lock.pendingAutoLogin())
        lock.clearPendingAutoLogin()
        assertEquals(null, lock.pendingAutoLogin())
    }

    @Test fun clearAlsoDropsThatProfilesPendingMarkerOnly() = runTest {
        val lock = CredentialLock(MemoryDataStore())
        lock.setPendingAutoLogin("a")
        lock.clear("b") // another profile: marker stays
        assertEquals("a", lock.pendingAutoLogin())
        lock.clear("a") // manual success / credential edit / removal, even though "a" was not locked
        assertEquals(null, lock.pendingAutoLogin())
    }

    @Test fun survivesANewInstanceOverTheSameStore() = runTest {
        // Same store = same file: what a process restart looks like.
        val store = MemoryDataStore()
        CredentialLock(store).lock("a")
        assertTrue(CredentialLock(store).isLocked("a"))
    }
}
