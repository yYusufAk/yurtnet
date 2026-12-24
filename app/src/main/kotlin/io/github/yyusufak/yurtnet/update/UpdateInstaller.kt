package io.github.yyusufak.yurtnet.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import io.github.yyusufak.yurtnet.core.Release
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/**
 * Hands a verified APK to [PackageInstaller]. In [InstallMode.SILENT] (Android 12+) `USER_ACTION_NOT_REQUIRED` lets the
 * system install without a prompt; in every other mode the system is told to ask, because a phone that will not install
 * silently may refuse instead of asking (see [InstallMode.of]). [InstallResultReceiver] passes the question on.
 * The result arrives at [InstallResultReceiver] (not exported), tagged with the session id recorded in [memory].
 * Android's signature check at install time is what actually decides whether the APK is trusted.
 */
class UpdateInstaller(
    private val context: Context,
    private val mode: InstallMode,
    private val memory: UpdateMemory = PrefsUpdateMemory.of(context),
) {

    /**
     * @throws InstallPermissionNeededException "install unknown apps" is not allowed for this app yet
     * @throws UpdateRejectedException the file is not a newer build of this app, or changed after verification
     * @throws IOException the session could not be written
     */
    @Throws(IOException::class)
    fun install(apk: File, release: Release) {
        val pm = context.packageManager
        if (!pm.canRequestPackageInstalls()) throw InstallPermissionNeededException()
        val archive = archiveInfo(pm, apk) ?: throw UpdateRejectedException("Not a readable APK")
        val installed = installedInfo(pm)
        if (!isUpdateOf(
                archivePackage = archive.packageName,
                archiveVersionCode = PackageInfoCompat.getLongVersionCode(archive),
                ourPackage = context.packageName,
                installedVersionCode = PackageInfoCompat.getLongVersionCode(installed),
            )
        ) {
            throw UpdateRejectedException("APK is not a newer build of this app")
        }

        val installer = pm.packageInstaller
        // Statuses of the sessions abandoned below must not match any recorded session, so forget ours first.
        memory.clearSession()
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
                setRequireUserAction(
                    if (mode == InstallMode.SILENT) PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED
                    else PackageInstaller.SessionParams.USER_ACTION_REQUIRED,
                )
            }
        }
        val id = installer.createSession(params)
        abandonOnFailure(abandon = { abandon(installer, id) }) {
            installer.openSession(id).use { session ->
                session.openWrite("yurtnet.apk", 0, apk.length()).use { out ->
                    // Hashed again on the way in: the file sat in the cache since it was verified.
                    apk.inputStream().use { copyVerified(it, out, release.sha256) }
                    session.fsync(out)
                }
                memory.beginSession(UpdateSession(id, release.tag, apk.name, mode))
                session.commit(statusReceiver(id))
            }
        }
    }

    private fun abandon(installer: PackageInstaller, id: Int) {
        memory.clearSession()
        try {
            installer.abandonSession(id)
        } catch (e: RuntimeException) {
            // Already gone.
        }
    }

    @Suppress("DEPRECATION") // the flag-object overloads only exist from API 33
    private fun archiveInfo(pm: PackageManager, apk: File): PackageInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apk.path, PackageManager.PackageInfoFlags.of(0))
        } else {
            pm.getPackageArchiveInfo(apk.path, 0)
        }

    @Suppress("DEPRECATION")
    private fun installedInfo(pm: PackageManager): PackageInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            pm.getPackageInfo(context.packageName, 0)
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

/** Runs [block]; whatever it throws (an I/O error, a rejected APK, a bug) first calls [abandon], then propagates. */
internal inline fun <T> abandonOnFailure(abandon: () -> Unit, block: () -> T): T {
    try {
        return block()
    } catch (e: Exception) {
        abandon()
        throw e
    }
}

/** The downloaded APK is a build of this very app with a higher versionCode (the system refuses downgrades anyway). */
internal fun isUpdateOf(
    archivePackage: String?,
    archiveVersionCode: Long,
    ourPackage: String,
    installedVersionCode: Long,
): Boolean = archivePackage == ourPackage && archiveVersionCode > installedVersionCode

/** Copies [input] to [output] and throws when its SHA-256 is not [expectedSha256] (checked after the last byte). */
@Throws(IOException::class)
internal fun copyVerified(input: InputStream, output: OutputStream, expectedSha256: String) {
    val digest = MessageDigest.getInstance("SHA-256")
    val buf = ByteArray(64 * 1024)
    while (true) {
        val n = input.read(buf)
        if (n == -1) break
        digest.update(buf, 0, n)
        output.write(buf, 0, n)
    }
    val actual = digest.digest().joinToString("") { "%02x".format(it) }
    if (!actual.equals(expectedSha256, ignoreCase = true)) throw UpdateRejectedException("APK changed after verification")
}
