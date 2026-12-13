package io.github.yyusufak.yurtnet.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInstaller
import android.os.Build
import io.github.yyusufak.yurtnet.core.Release
import java.io.File
import java.io.IOException

/**
 * Hands a verified APK to [PackageInstaller]. From Android 12 on, the first update the user approves makes this
 * app the installer of record; after that `USER_ACTION_NOT_REQUIRED` lets later updates install without a prompt
 * (the system decides; when it still wants a tap, [InstallResultReceiver] posts a notification).
 * The result arrives at [InstallResultReceiver] (not exported).
 */
class UpdateInstaller(private val context: Context) {

    /** Without the "install unknown apps" permission the user is sent to grant it, the APK stays in the cache. */
    @Throws(IOException::class)
    fun install(apk: File, @Suppress("UNUSED_PARAMETER") release: Release) {
        val pm = context.packageManager
        if (!pm.canRequestPackageInstalls()) {
            UpdateNotification.showNeedsPermission(context)
            return
        }
        val installer = pm.packageInstaller
        // A session left waiting for a tap by an earlier run would only pile up.
        for (old in installer.mySessions) {
            try {
                installer.abandonSession(old.sessionId)
            } catch (e: SecurityException) {
                // Not ours to abandon any more.
            }
        }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("yurtnet.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                session.commit(statusReceiver(id))
            }
        } catch (e: IOException) {
            installer.abandonSession(id)
            throw e
        } catch (e: RuntimeException) {
            installer.abandonSession(id)
            throw e
        }
    }

    /**
     * An explicit, in-app component. The system adds the status extras to this intent when it fires it, which is
     * why the PendingIntent must be MUTABLE from Android 12 on (an immutable one would arrive without them).
     */
    private fun statusReceiver(sessionId: Int): IntentSender {
        val intent = Intent(context, InstallResultReceiver::class.java).setPackage(context.packageName)
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(
            context,
            sessionId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or mutable,
        ).intentSender
    }
}
