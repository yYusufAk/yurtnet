package io.github.yyusufak.yurtnet.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import io.github.yyusufak.yurtnet.core.QuotaAlerts
import io.github.yyusufak.yurtnet.ui.home.StarAsks
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** User-facing switches kept in DataStore. The settings screen (Task 12) is built on this. */
class AppSettings(private val dataStore: DataStore<Preferences>) {

    /** "Düşünce otomatik bağlan": log in again by itself when the portal session drops. On by default. */
    val autoReconnect: Flow<Boolean> = dataStore.data.map { it[AUTO_RECONNECT] ?: true }

    suspend fun setAutoReconnect(enabled: Boolean) {
        dataStore.edit { it[AUTO_RECONNECT] = enabled }
    }

    /** True once the notification permission dialog was shown, so it is not repeated on every connect. */
    val notificationPermissionAsked: Flow<Boolean> = dataStore.data.map { it[NOTIFICATION_ASKED] ?: false }

    suspend fun markNotificationPermissionAsked() {
        dataStore.edit { it[NOTIFICATION_ASKED] = true }
    }

    /** "Kota uyarıları": notify when the quota runs low (Task 16 reads it). On by default. */
    val quotaAlerts: Flow<Boolean> = dataStore.data.map { it[QUOTA_ALERTS] ?: true }

    suspend fun setQuotaAlerts(enabled: Boolean) {
        dataStore.edit { it[QUOTA_ALERTS] = enabled }
    }

    /** "Kota uyarıları" warns when this many GB (or less) of the general quota are left. */
    val quotaAlertGb: Flow<Int> = dataStore.data.map { it[QUOTA_ALERT_GB] ?: QuotaAlerts.DEFAULT_THRESHOLD_GB }

    suspend fun setQuotaAlertGb(gb: Int) {
        dataStore.edit { it[QUOTA_ALERT_GB] = gb }
    }

    /** "Uygulama kapalıyken de bağlan": connect on its own while the app is closed; with [autoReconnect] it forms [closedAppAutoLogin]. On by default. */
    val autoConnectWhenClosed: Flow<Boolean> = dataStore.data.map { it[AUTO_CONNECT_WHEN_CLOSED] ?: true }

    suspend fun setAutoConnectWhenClosed(enabled: Boolean) {
        dataStore.edit { it[AUTO_CONNECT_WHEN_CLOSED] = enabled }
    }

    /**
     * Whether the app may log in on its own while it is closed: both "Düşünce otomatik bağlan" and "Uygulama
     * kapalıyken de bağlan" must be on. The Wi-Fi watch and the 15-minute fallback follow this one flow.
     */
    val closedAppAutoLogin: Flow<Boolean> =
        dataStore.data.map { (it[AUTO_RECONNECT] ?: true) && (it[AUTO_CONNECT_WHEN_CLOSED] ?: true) }.distinctUntilChanged()

    /**
     * True while the system refuses to start the reconnect service from the background, so closed-app login
     * falls back to a check every 15 minutes (the settings screen says so). Also means "that periodic work is scheduled".
     */
    val backgroundRestricted: Flow<Boolean> = dataStore.data.map { it[BACKGROUND_RESTRICTED] ?: false }

    suspend fun setBackgroundRestricted(restricted: Boolean) {
        dataStore.edit { it[BACKGROUND_RESTRICTED] = restricted }
    }

    /**
     * The user pressed Kes (disconnected on purpose) and has not connected on purpose since. Persisted so that
     * the closed-app login, which runs in a process of its own, respects it. See ReconnectTrigger.
     */
    val userPaused: Flow<Boolean> = dataStore.data.map { it[USER_PAUSED] ?: false }

    suspend fun setUserPaused(paused: Boolean) {
        dataStore.edit { it[USER_PAUSED] = paused }
    }

    /** "Otomatik güncelle": look for a new release on its own (the updater task reads it). On by default. */
    val autoUpdate: Flow<Boolean> = dataStore.data.map { it[AUTO_UPDATE] ?: true }

    suspend fun setAutoUpdate(enabled: Boolean) {
        dataStore.edit { it[AUTO_UPDATE] = enabled }
    }

    /** True once the user dismissed the first-run "not official" notice on the home screen. */
    val disclaimerDismissed: Flow<Boolean> = dataStore.data.map { it[DISCLAIMER_DISMISSED] ?: false }

    suspend fun dismissDisclaimer() {
        dataStore.edit { it[DISCLAIMER_DISMISSED] = true }
    }

    /** What the user did with the card that asks for a GitHub star. */
    val starAsks: Flow<StarAsks> = dataStore.data.map {
        StarAsks(it[STAR_DISMISSALS] ?: 0, it[STAR_DISMISSED_AT] ?: 0, it[STAR_DONE] ?: false)
    }.distinctUntilChanged()

    suspend fun dismissStar(nowMs: Long) {
        dataStore.edit {
            it[STAR_DISMISSALS] = (it[STAR_DISMISSALS] ?: 0) + 1
            it[STAR_DISMISSED_AT] = nowMs
        }
    }

    suspend fun markStarDone() {
        dataStore.edit { it[STAR_DONE] = true }
    }

    private companion object {
        val STAR_DISMISSALS = intPreferencesKey("star_dismissals")
        val STAR_DISMISSED_AT = longPreferencesKey("star_dismissed_at")
        val STAR_DONE = booleanPreferencesKey("star_done")
        val BACKGROUND_RESTRICTED = booleanPreferencesKey("background_restricted")
        val USER_PAUSED = booleanPreferencesKey("user_paused")
        val QUOTA_ALERTS = booleanPreferencesKey("quota_alerts")
        val QUOTA_ALERT_GB = intPreferencesKey("quota_alert_gb")
        val AUTO_CONNECT_WHEN_CLOSED = booleanPreferencesKey("auto_connect_when_closed")
        val AUTO_UPDATE = booleanPreferencesKey("auto_update")
        val DISCLAIMER_DISMISSED = booleanPreferencesKey("disclaimer_dismissed")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        val NOTIFICATION_ASKED = booleanPreferencesKey("notification_permission_asked")
    }
}
