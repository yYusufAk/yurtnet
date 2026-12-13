package io.github.yyusufak.yurtnet.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.content.IntentCompat
import java.io.File

/** What to do about a [PackageInstaller] status. */
enum class InstallAction {
    /** The system wants the user's tap: post the notification. */
    ASK_USER,

    /** Installed (the app is usually being replaced right now). */
    DONE,

    /** Refused or failed: forget the downloaded file. */
    DISCARD;

    companion object {
        fun of(status: Int): InstallAction = when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> ASK_USER
            PackageInstaller.STATUS_SUCCESS -> DONE
            else -> DISCARD
        }
    }
}

/** Receives the result of the update's install session. Not exported: only the system's PendingIntent reaches it. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        when (InstallAction.of(status)) {
            InstallAction.ASK_USER -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) ?: return
                UpdateNotification.showReady(context, confirm)
            }
            InstallAction.DONE -> {
                UpdateNotification.cancelReady(context)
                cleanUp(context)
            }
            InstallAction.DISCARD -> {
                UpdateNotification.cancelReady(context)
                cleanUp(context)
            }
        }
    }

    private fun cleanUp(context: Context) {
        File(context.cacheDir, UpdateWorker.CACHE_DIR).listFiles()?.forEach { it.delete() }
    }
}
