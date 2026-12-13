package io.github.yyusufak.yurtnet.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.yyusufak.yurtnet.core.PackageType
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.core.QuotaPackage
import java.time.LocalDate
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

/** A quota that was just fetched, with the id of the profile it was fetched for (null when unknown). */
data class SavedQuota(val profileId: String?, val state: PortalState.LoggedIn)

/** Last known quota, so the home screen can paint instantly from disk. Holds no credentials. */
class StateCache(private val dataStore: DataStore<Preferences>) {

    private val savedFlow = MutableSharedFlow<SavedQuota>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /**
     * Emits every freshly fetched quota right after [save] stored it (never the value read from disk at
     * start-up). Whoever fetched it, this is the one place that sees it: the quota alerts hang here.
     */
    val saved: SharedFlow<SavedQuota> = savedFlow

    private val clearedFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Emits right after [clear] emptied the cache: whatever shows the cached quota (the widget) must redraw. */
    val cleared: SharedFlow<Unit> = clearedFlow

    /** [profileId] is the profile this fetch was made for; it travels with [saved] so alerts are kept per profile. */
    suspend fun save(state: PortalState.LoggedIn, atMs: Long, profileId: String? = null) {
        val json = JSONObject().put("name", state.fullName).put(
            "quotas",
            JSONArray().also { arr ->
                state.quotas.forEach {
                    arr.put(
                        JSONObject().put("type", it.type.name).put("total", it.totalMb)
                            .put("remaining", it.remainingMb).put("start", it.start.toString())
                            .put("end", it.end.toString()).put("secs", it.remainingTimeSec),
                    )
                }
            },
        ).toString()
        dataStore.edit {
            it[STATE] = json
            it[AT] = atMs
        }
        savedFlow.tryEmit(SavedQuota(profileId, state))
    }

    /** Forgets the cached quota, e.g. when the selected profile changes (the cache is not per profile). */
    suspend fun clear() {
        dataStore.edit {
            it.remove(STATE)
            it.remove(AT)
        }
        clearedFlow.tryEmit(Unit)
    }

    /** Emits null when nothing is cached or the cached data cannot be parsed. */
    fun last(): Flow<Pair<PortalState.LoggedIn, Long>?> = dataStore.data.map { prefs ->
        val raw = prefs[STATE] ?: return@map null
        val at = prefs[AT] ?: return@map null
        runCatching {
            val json = JSONObject(raw)
            val arr = json.getJSONArray("quotas")
            val quotas = (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                QuotaPackage(
                    PackageType.valueOf(o.getString("type")),
                    o.getDouble("total"),
                    o.getDouble("remaining"),
                    LocalDate.parse(o.getString("start")),
                    LocalDate.parse(o.getString("end")),
                    o.getLong("secs"),
                )
            }
            PortalState.LoggedIn(json.getString("name"), quotas) to at
        }.getOrNull()
    }

    fun isStale(atMs: Long, nowMs: Long): Boolean = nowMs - atMs > STALE_AFTER_MS

    private companion object {
        const val STALE_AFTER_MS = 300_000L
        val STATE = stringPreferencesKey("last_state")
        val AT = longPreferencesKey("last_state_at")
    }
}
