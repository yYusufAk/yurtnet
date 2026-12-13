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

    @Test fun closedAppAutoLoginNeedsBothSwitches() = runTest {
        val settings = AppSettings(MemoryDataStore())
        assertTrue(settings.closedAppAutoLogin.first())
        settings.setAutoReconnect(false)
        assertFalse(settings.closedAppAutoLogin.first())
        settings.setAutoReconnect(true)
        settings.setAutoConnectWhenClosed(false)
        assertFalse(settings.closedAppAutoLogin.first())
        settings.setAutoConnectWhenClosed(true)
        assertTrue(settings.closedAppAutoLogin.first())
    }

    @Test fun backgroundRestrictedAndUserPauseDefaultOffAndPersist() = runTest {
        val store = MemoryDataStore()
        val settings = AppSettings(store)
        assertFalse(settings.backgroundRestricted.first())
        assertFalse(settings.userPaused.first())
        settings.setBackgroundRestricted(true)
        settings.setUserPaused(true)
        assertTrue(AppSettings(store).backgroundRestricted.first())
        assertTrue(AppSettings(store).userPaused.first())
        settings.setUserPaused(false)
        assertFalse(AppSettings(store).userPaused.first())
        assertTrue(AppSettings(store).backgroundRestricted.first())
    }
}
