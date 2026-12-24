package io.github.yyusufak.yurtnet.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.content.IntentCompat
import io.github.yyusufak.yurtnet.YurtNetApp
import java.io.File

/** What to do about a [PackageInstaller] status. */
enum class InstallAction {
    /** The system wants the user's tap: post the notification. */
    ASK_USER,

    /** Installed (the app is usually being replaced right now). */
    DONE,

    /** Refused or failed (signature mismatch, user abort ...): forget the download and the release. */
    DISCARD;

    companion object {
        fun of(status: Int): InstallAction = when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> ASK_USER
            PackageInstaller.STATUS_SUCCESS -> DONE
            else -> DISCARD
        }
    }
}

/**
 * Applies one install status. Only a status of the session recorded in [memory] counts: the late "aborted" of a
 * session the installer replaced must neither delete the fresh verified APK nor cancel its notification.
 * A failed session's release is remembered, so automatic checks skip it until a newer one appears (except after
 * a storage failure, which is not a property of the release). A refused [InstallMode.SILENT] install says nothing about
 * the release either: it only means this phone must be asked, which the next check does. [ended] runs after a failure.
 */
class InstallResultHandler(
    private val memory: UpdateMemory,
    private val cancelReady: () -> Unit,
    private val deleteApk: (fileName: String) -> Unit,
    private val ended: () -> Unit = {},
) {
    fun handle(sessionId: Int, status: Int, askUser: (InstallMode) -> Unit) {
        val session = memory.session()?.takeIf { it.id == sessionId } ?: return
        val action = InstallAction.of(status)
        if (action == InstallAction.ASK_USER) {
            askUser(session.mode)
            return
        }
        cancelReady()
        deleteApk(session.fileName)
        memory.clearSession()
        when {
            action == InstallAction.DONE -> memory.clearFailure()
            // Low storage passes: the same release may install fine tomorrow.
            status == PackageInstaller.STATUS_FAILURE_STORAGE -> Unit
            session.mode == InstallMode.SILENT && status == PackageInstaller.STATUS_FAILURE_ABORTED -> memory.markSilentRefused()
            else -> memory.recordFailure(FailedUpdate(session.tag, status))
        }
        if (action == InstallAction.DISCARD) ended()
    }
}

/** Receives the result of the update's install session. Not exported: only the system's PendingIntent reaches it. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val container = (context.applicationContext as YurtNetApp).container
        val handler = InstallResultHandler(
            memory = PrefsUpdateMemory.of(context),
            cancelReady = { UpdateNotification.cancelReady(context) },
            deleteApk = { name -> File(File(context.cacheDir, UpdateWorker.CACHE_DIR), File(name).name).delete() },
            ended = {
                container.installConfirm.value = null
                container.installFailed.tryEmit(Unit)
            },
        )
        handler.handle(sessionId, status) { mode ->
            val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) ?: return@handle
            val manual = mode == InstallMode.MANUAL
            // The activity opens it; the (then quiet) notification is the way back for a user who left meanwhile.
            if (manual) container.installConfirm.value = Intent(confirm)
            UpdateNotification.showReady(context, confirm, quiet = manual)
        }
    }
}
