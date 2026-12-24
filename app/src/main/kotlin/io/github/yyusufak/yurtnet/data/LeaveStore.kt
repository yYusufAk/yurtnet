package io.github.yyusufak.yurtnet.data

import io.github.yyusufak.yurtnet.core.BizSession
import io.github.yyusufak.yurtnet.core.LeaveDates
import io.github.yyusufak.yurtnet.core.LeaveMode
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** A leave the student takes again and again ("Ev"): where to, and how the dates are usually chosen. */
data class LeaveProfile(
    val id: String,
    val name: String,
    /** The address's id at GSB BİZ; [address] is its text, kept to show while the list is not loaded. */
    val addressId: String,
    val address: String,
    val phone: String,
    val note: String,
    val mode: LeaveMode = LeaveMode.WEEKEND,
    val days: Int = LeaveDates.MIN_DAYS,
)

/**
 * The GSB BİZ session and the leave profiles, each in its own encrypted file, so that signing out or a session that
 * cannot be read never costs the student their profiles. No name, ID number or e-Devlet password is stored.
 */
class LeaveStore(private val sessionFile: File, private val profilesFile: File, private val crypto: Crypto) {
    private val mutex = Mutex()

    suspend fun session(): BizSession? = locked {
        val o = read(sessionFile) ?: return@locked null
        BizSession(o.getString("token"), if (o.isNull("expires")) null else o.getLong("expires"), o.optString("renew").ifEmpty { null })
    }

    suspend fun saveSession(session: BizSession): Boolean = locked {
        val json = JSONObject().put("token", session.token).put("expires", session.expiresAtMs ?: JSONObject.NULL)
        session.renewWith?.let { json.put("renew", it) }
        write(sessionFile, json)
        true
    } ?: false

    suspend fun clearSession() {
        locked { sessionFile.delete() }
    }

    suspend fun profiles(): List<LeaveProfile> = locked {
        val rows = read(profilesFile)?.getJSONArray("profiles") ?: return@locked emptyList()
        (0 until rows.length()).map { profile(rows.getJSONObject(it)) }
    }.orEmpty()

    suspend fun saveProfiles(list: List<LeaveProfile>): Boolean = locked {
        // Never destroy profiles we could not read (the failure may be transient): keep the first such file aside.
        val aside = File(profilesFile.absolutePath + ".unreadable")
        if (!aside.exists() && runCatching { read(profilesFile) }.isFailure) check(profilesFile.renameTo(aside)) { "aside failed" }
        val rows = JSONArray()
        for (p in list) {
            rows.put(
                JSONObject().put("id", p.id).put("name", p.name).put("addressId", p.addressId).put("address", p.address)
                    .put("phone", p.phone).put("note", p.note).put("mode", p.mode.name).put("days", p.days),
            )
        }
        write(profilesFile, JSONObject().put("v", 1).put("profiles", rows))
        true
    } ?: false

    private fun profile(o: JSONObject) = LeaveProfile(
        id = o.getString("id"),
        name = o.getString("name"),
        addressId = o.getString("addressId"),
        address = o.getString("address"),
        phone = o.getString("phone"),
        note = o.getString("note"),
        mode = LeaveMode.entries.firstOrNull { it.name == o.optString("mode") } ?: LeaveMode.WEEKEND,
        days = o.optInt("days", LeaveDates.MIN_DAYS),
    )

    /** Null when [block] fails: a full disk, a corrupt file or a lost key must not crash the app. */
    private suspend fun <T> locked(block: () -> T): T? =
        withContext(Dispatchers.IO) { mutex.withLock { runCatching(block).getOrNull() } }

    private fun read(file: File): JSONObject? =
        if (file.exists()) JSONObject(String(crypto.decrypt(file.readBytes()), Charsets.UTF_8)) else null

    private fun write(file: File, json: JSONObject) {
        val blob = crypto.encrypt(json.toString().toByteArray(Charsets.UTF_8))
        file.absoluteFile.parentFile?.mkdirs()
        val tmp = File(file.absolutePath + ".tmp")
        tmp.writeBytes(blob)
        if (!tmp.renameTo(file)) {
            file.delete()
            check(tmp.renameTo(file)) { "rename failed" }
        }
    }
}
