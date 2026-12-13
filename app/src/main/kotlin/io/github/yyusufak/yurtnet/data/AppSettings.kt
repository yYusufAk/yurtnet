package io.github.yyusufak.yurtnet.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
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

    /** "Uygulama kapalıyken de bağlan": connect on its own while the app is closed (Task 17 reads it). On by default. */
    val autoConnectWhenClosed: Flow<Boolean> = dataStore.data.map { it[AUTO_CONNECT_WHEN_CLOSED] ?: true }

    suspend fun setAutoConnectWhenClosed(enabled: Boolean) {
        dataStore.edit { it[AUTO_CONNECT_WHEN_CLOSED] = enabled }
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

    private companion object {
        val QUOTA_ALERTS = booleanPreferencesKey("quota_alerts")
        val AUTO_CONNECT_WHEN_CLOSED = booleanPreferencesKey("auto_connect_when_closed")
        val AUTO_UPDATE = booleanPreferencesKey("auto_update")
        val DISCLAIMER_DISMISSED = booleanPreferencesKey("disclaimer_dismissed")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        val NOTIFICATION_ASKED = booleanPreferencesKey("notification_permission_asked")
    }
}
