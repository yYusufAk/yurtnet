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
    private val handler = InstallResultHandler(memory, { log += "cancel" }, { log += "delete:$it" }, { ended++ })
    private var ended = 0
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

    @Test fun modeFollowsWhoAskedAndWhatThePhoneAllows() {
        for (xiaomi in listOf(true, false)) for (refused in listOf(true, false)) {
            assertEquals(InstallMode.MANUAL, InstallMode.of(manual = true, xiaomi = xiaomi, silentRefused = refused))
        }
        assertEquals(InstallMode.ASK, InstallMode.of(manual = false, xiaomi = true, silentRefused = false))
        assertEquals(InstallMode.ASK, InstallMode.of(manual = false, xiaomi = false, silentRefused = true))
        assertEquals(InstallMode.SILENT, InstallMode.of(manual = false, xiaomi = false, silentRefused = false))
    }

    @Test fun theQuestionKnowsWhoStartedTheUpdate() {
        for (mode in InstallMode.entries) {
            memory.beginSession(session.copy(mode = mode))
            var asked: InstallMode? = null
            handler.handle(7, PackageInstaller.STATUS_PENDING_USER_ACTION) { asked = it }
            assertEquals(mode, asked)
        }
        assertEquals(0, ended)
    }

    @Test fun aRefusedSilentInstallMeansAskNextTimeNotABadRelease() {
        memory.beginSession(session.copy(mode = InstallMode.SILENT))
        handler.handle(7, PackageInstaller.STATUS_FAILURE_ABORTED) { }
        assertEquals(true, memory.silentRefused())
        assertNull(memory.failed())
        assertEquals(1, ended)
    }

    @Test fun aRefusedQuestionIsRememberedAndReported() {
        memory.beginSession(session.copy(mode = InstallMode.MANUAL))
        handler.handle(7, PackageInstaller.STATUS_FAILURE_ABORTED) { }
        assertEquals(false, memory.silentRefused())
        assertEquals(FailedUpdate("v1.1.0", PackageInstaller.STATUS_FAILURE_ABORTED), memory.failed())
        assertEquals(1, ended)
    }

    @Test fun aSuccessIsNotReportedAsAFailure() {
        memory.beginSession(session)
        handler.handle(7, PackageInstaller.STATUS_SUCCESS) { }
        assertEquals(0, ended)
    }

    @Test fun availableReleaseIsKeptUntilCleared() {
        assertNull(memory.available())
        memory.setAvailable("v1.1.0")
        memory.beginSession(session); memory.clearSession(); memory.clearFailure()
        assertEquals("v1.1.0", memory.available())
        memory.setAvailable(null)
        assertNull(memory.available())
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
