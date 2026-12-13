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

    private companion object {
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        val NOTIFICATION_ASKED = booleanPreferencesKey("notification_permission_asked")
    }
}
