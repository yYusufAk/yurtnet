package io.github.yyusufak.yurtnet.update

import android.content.Context
import android.content.SharedPreferences

/** The install session this app opened for [tag]; [fileName] is the APK inside the update cache directory. */
data class UpdateSession(val id: Int, val tag: String, val fileName: String)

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
}

/** Kept in SharedPreferences (the receiver needs a synchronous read). Values are strings only. */
class PrefsUpdateMemory(private val prefs: SharedPreferences) : UpdateMemory {

    override fun session(): UpdateSession? {
        val id = prefs.getString(SESSION_ID, null)?.toIntOrNull() ?: return null
        val tag = prefs.getString(SESSION_TAG, null) ?: return null
        val file = prefs.getString(SESSION_FILE, null) ?: return null
        return UpdateSession(id, tag, file)
    }

    override fun beginSession(session: UpdateSession) {
        prefs.edit()
            .putString(SESSION_ID, session.id.toString())
            .putString(SESSION_TAG, session.tag)
            .putString(SESSION_FILE, session.fileName)
            .commit()
    }

    override fun clearSession() {
        prefs.edit().remove(SESSION_ID).remove(SESSION_TAG).remove(SESSION_FILE).commit()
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

    companion object {
        private const val SESSION_ID = "session_id"
        private const val SESSION_TAG = "session_tag"
        private const val SESSION_FILE = "session_file"
        private const val FAILED_TAG = "failed_tag"
        private const val FAILED_STATUS = "failed_status"

        fun of(context: Context): UpdateMemory =
            PrefsUpdateMemory(context.applicationContext.getSharedPreferences("update_state", Context.MODE_PRIVATE))
    }
}
