package io.github.yyusufak.yurtnet.update

import android.content.pm.PackageInstaller
import org.junit.Assert.assertEquals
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
}
