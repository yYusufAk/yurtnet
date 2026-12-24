package io.github.yyusufak.yurtnet.update

import android.content.Context
import android.content.SharedPreferences

/** How an update is handed to the system's installer. */
enum class InstallMode {
    /** The user pressed "check now" and is looking at the app: open the system's confirmation right away. */
    MANUAL,

    /** Found by the daily check, but this phone wants the user's yes: a notification asks. */
    ASK,

    /** Found by the daily check; the system may install it without asking (Android 12+). */
    SILENT;

    companion object {
        /**
         * Xiaomi's MIUI / HyperOS refuses every install without a confirmation unless the installer is on its own list
         * ("Permission denied", seen on HyperOS 2), and asks nobody. Any other phone that did so once
         * ([silentRefused]) is asked from then on too.
         */
        fun of(manual: Boolean, xiaomi: Boolean, silentRefused: Boolean): InstallMode = when {
            manual -> MANUAL
            xiaomi || silentRefused -> ASK
            else -> SILENT
        }
    }
}

/** The install session this app opened for [tag]; [fileName] is the APK inside the update cache directory. */
data class UpdateSession(val id: Int, val tag: String, val fileName: String, val mode: InstallMode = InstallMode.ASK)

/** A release whose install ended badly (signature mismatch, user refused ...), and the PackageInstaller status. */
data class FailedUpdate(val tag: String, val status: Int)

/**
 * What the updater must remember between processes: which install session is current (so a late status of an
 * abandoned session cannot touch the fresh download) and which release failed to install (so the daily check
 * does not fetch the same APK again; the manual button ignores this).
 */
interface UpdateMemory {
    fun session(): UpdateSession?
    fun beginSession(session: UpdateSession)
    fun clearSession()
    fun failed(): FailedUpdate?
    fun recordFailure(failure: FailedUpdate)
    fun clearFailure()

    /** The newest release a check found, for the card on the home screen; null when there is none. */
    fun available(): String?
    fun setAvailable(tag: String?)

    /** This phone refused an install without a confirmation ([InstallMode.SILENT]). */
    fun silentRefused(): Boolean
    fun markSilentRefused()
}

/** Kept in SharedPreferences (the receiver needs a synchronous read). Values are strings only. */
class PrefsUpdateMemory(private val prefs: SharedPreferences) : UpdateMemory {

    override fun session(): UpdateSession? {
        val id = prefs.getString(SESSION_ID, null)?.toIntOrNull() ?: return null
        val tag = prefs.getString(SESSION_TAG, null) ?: return null
        val file = prefs.getString(SESSION_FILE, null) ?: return null
        val mode = InstallMode.entries.firstOrNull { it.name == prefs.getString(SESSION_MODE, null) } ?: InstallMode.ASK
        return UpdateSession(id, tag, file, mode)
    }

    override fun beginSession(session: UpdateSession) {
        prefs.edit()
            .putString(SESSION_ID, session.id.toString())
            .putString(SESSION_TAG, session.tag)
            .putString(SESSION_FILE, session.fileName)
            .putString(SESSION_MODE, session.mode.name)
            .commit()
    }

    override fun clearSession() {
        prefs.edit().remove(SESSION_ID).remove(SESSION_TAG).remove(SESSION_FILE).remove(SESSION_MODE).commit()
    }

    override fun failed(): FailedUpdate? {
        val tag = prefs.getString(FAILED_TAG, null) ?: return null
        return FailedUpdate(tag, prefs.getString(FAILED_STATUS, null)?.toIntOrNull() ?: -1)
    }

    override fun recordFailure(failure: FailedUpdate) {
        prefs.edit().putString(FAILED_TAG, failure.tag).putString(FAILED_STATUS, failure.status.toString()).commit()
    }

    override fun clearFailure() {
        prefs.edit().remove(FAILED_TAG).remove(FAILED_STATUS).commit()
    }

    override fun available(): String? = prefs.getString(AVAILABLE_TAG, null)

    override fun setAvailable(tag: String?) {
        if (tag == available()) return
        prefs.edit().apply { if (tag == null) remove(AVAILABLE_TAG) else putString(AVAILABLE_TAG, tag) }.commit()
    }

    override fun silentRefused(): Boolean = prefs.getString(SILENT_REFUSED, null) != null

    override fun markSilentRefused() {
        prefs.edit().putString(SILENT_REFUSED, "1").commit()
    }

    companion object {
        private const val SESSION_ID = "session_id"
        private const val SESSION_TAG = "session_tag"
        private const val SESSION_FILE = "session_file"
        private const val SESSION_MODE = "session_mode"
        private const val AVAILABLE_TAG = "available_tag"
        private const val SILENT_REFUSED = "silent_refused"
        private const val FAILED_TAG = "failed_tag"
        private const val FAILED_STATUS = "failed_status"

        fun of(context: Context): UpdateMemory =
            PrefsUpdateMemory(context.applicationContext.getSharedPreferences("update_state", Context.MODE_PRIVATE))
    }
}
