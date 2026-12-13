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
}
