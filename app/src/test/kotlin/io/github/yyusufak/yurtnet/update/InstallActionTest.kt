package io.github.yyusufak.yurtnet.update

import android.content.pm.PackageInstaller
import io.github.yyusufak.yurtnet.data.FakePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InstallActionTest {
    @Test fun pendingUserActionAsksTheUser() {
        assertEquals(InstallAction.ASK_USER, InstallAction.of(PackageInstaller.STATUS_PENDING_USER_ACTION))
    }

    @Test fun successIsDone() {
        assertEquals(InstallAction.DONE, InstallAction.of(PackageInstaller.STATUS_SUCCESS))
    }

    @Test fun everythingElseDiscardsTheDownload() {
        for (s in listOf(
            PackageInstaller.STATUS_FAILURE,
            PackageInstaller.STATUS_FAILURE_ABORTED,
            PackageInstaller.STATUS_FAILURE_BLOCKED,
            PackageInstaller.STATUS_FAILURE_CONFLICT,
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
            PackageInstaller.STATUS_FAILURE_INVALID,
            PackageInstaller.STATUS_FAILURE_STORAGE,
            42,
        )) assertEquals(s.toString(), InstallAction.DISCARD, InstallAction.of(s))
    }

    // --- InstallResultHandler ---------------------------------------------------------------------------

    private val memory = PrefsUpdateMemory(FakePrefs())
    private val log = mutableListOf<String>()
    private val handler = InstallResultHandler(memory, { log += "cancel" }, { log += "delete:$it" })
    private val session = UpdateSession(7, "v1.1.0", "yurtnet-1.1.0.apk")

    @Test fun statusOfAnotherSessionChangesNothing() {
        memory.beginSession(session)
        handler.handle(6, PackageInstaller.STATUS_FAILURE_ABORTED) { log += "ask" }
        handler.handle(-1, PackageInstaller.STATUS_SUCCESS) { log += "ask" }
        handler.handle(6, PackageInstaller.STATUS_PENDING_USER_ACTION) { log += "ask" }
        assertEquals(emptyList<String>(), log)
        assertEquals(session, memory.session())
        assertNull(memory.failed())
    }

    @Test fun noRecordedSessionIgnoresEverything() {
        handler.handle(7, PackageInstaller.STATUS_FAILURE_ABORTED) { log += "ask" }
        assertEquals(emptyList<String>(), log)
    }

    @Test fun pendingUserActionOfTheCurrentSessionAsks() {
        memory.beginSession(session)
        handler.handle(7, PackageInstaller.STATUS_PENDING_USER_ACTION) { log += "ask" }
        assertEquals(listOf("ask"), log)
        assertEquals(session, memory.session())
    }

    @Test fun failureDeletesOnlyThisSessionsFileAndRemembersTheTag() {
        memory.beginSession(session)
        handler.handle(7, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE) { log += "ask" }
        assertEquals(listOf("cancel", "delete:yurtnet-1.1.0.apk"), log)
        assertNull(memory.session())
        assertEquals(FailedUpdate("v1.1.0", PackageInstaller.STATUS_FAILURE_INCOMPATIBLE), memory.failed())
    }

    @Test fun storageFailureIsNotRememberedButStillCleansUp() {
        memory.beginSession(session)
        handler.handle(7, PackageInstaller.STATUS_FAILURE_STORAGE) { log += "ask" }
        assertEquals(listOf("cancel", "delete:yurtnet-1.1.0.apk"), log)
        assertNull(memory.session())
        assertNull(memory.failed())
    }

    @Test fun successForgetsEarlierFailure() {
        memory.recordFailure(FailedUpdate("v1.0.5", PackageInstaller.STATUS_FAILURE_ABORTED))
        memory.beginSession(session)
        handler.handle(7, PackageInstaller.STATUS_SUCCESS) { log += "ask" }
        assertEquals(listOf("cancel", "delete:yurtnet-1.1.0.apk"), log)
        assertNull(memory.session())
        assertNull(memory.failed())
    }

    @Test fun lateStatusAfterTheSessionWasHandledIsIgnored() {
        memory.beginSession(session)
        handler.handle(7, PackageInstaller.STATUS_FAILURE_ABORTED) { }
        log.clear()
        handler.handle(7, PackageInstaller.STATUS_FAILURE_ABORTED) { }
        assertEquals(emptyList<String>(), log)
    }

    @Test fun memoryRoundTrips() {
        assertNull(memory.session()); assertNull(memory.failed())
        memory.beginSession(session)
        memory.recordFailure(FailedUpdate("v2.0.0", 4))
        assertEquals(session, memory.session())
        assertEquals(FailedUpdate("v2.0.0", 4), memory.failed())
        memory.clearSession(); memory.clearFailure()
        assertNull(memory.session()); assertNull(memory.failed())
    }
}
