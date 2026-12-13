package io.github.yyusufak.yurtnet.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsTest {
    @Test fun autoReconnectDefaultsToOnAndPersists() = runTest {
        val store = MemoryDataStore()
        val settings = AppSettings(store)
        assertTrue(settings.autoReconnect.first())
        settings.setAutoReconnect(false)
        assertFalse(AppSettings(store).autoReconnect.first())
        settings.setAutoReconnect(true)
        assertTrue(settings.autoReconnect.first())
    }

    @Test fun notificationPermissionAskedOnce() = runTest {
        val settings = AppSettings(MemoryDataStore())
        assertFalse(settings.notificationPermissionAsked.first())
        settings.markNotificationPermissionAsked()
        assertTrue(settings.notificationPermissionAsked.first())
    }

    @Test fun extraSwitchesDefaultToOnAndPersist() = runTest {
        val store = MemoryDataStore()
        val settings = AppSettings(store)
        assertTrue(settings.quotaAlerts.first())
        assertTrue(settings.autoConnectWhenClosed.first())
        assertTrue(settings.autoUpdate.first())
        settings.setQuotaAlerts(false)
        settings.setAutoConnectWhenClosed(false)
        settings.setAutoUpdate(false)
        val again = AppSettings(store)
        assertFalse(again.quotaAlerts.first())
        assertFalse(again.autoConnectWhenClosed.first())
        assertFalse(again.autoUpdate.first())
        // Independent keys: turning one off leaves auto-reconnect alone.
        assertTrue(again.autoReconnect.first())
    }

    @Test fun disclaimerShownUntilDismissed() = runTest {
        val store = MemoryDataStore()
        val settings = AppSettings(store)
        assertFalse(settings.disclaimerDismissed.first())
        settings.dismissDisclaimer()
        assertTrue(AppSettings(store).disclaimerDismissed.first())
    }
}
