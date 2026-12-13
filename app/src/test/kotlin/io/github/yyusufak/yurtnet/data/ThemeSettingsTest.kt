package io.github.yyusufak.yurtnet.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.yyusufak.yurtnet.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ThemeSettingsTest {
    private class MemoryDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    @Test fun defaultsToSystem() = runTest {
        assertEquals(ThemeMode.SYSTEM, ThemeSettings(MemoryDataStore()).mode.first())
    }

    @Test fun persistsChoice() = runTest {
        val settings = ThemeSettings(MemoryDataStore())
        settings.set(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, settings.mode.first())
    }

    @Test fun unknownStoredValueFallsBackToSystem() = runTest {
        val store = MemoryDataStore()
        store.edit { it[stringPreferencesKey("theme_mode")] = "PURPLE" }
        assertEquals(ThemeMode.SYSTEM, ThemeSettings(store).mode.first())
    }

    @Test fun resolveFollowsSystemOnlyInSystemMode() {
        assertEquals(true, ThemeMode.SYSTEM.isDark(systemDark = true))
        assertEquals(false, ThemeMode.SYSTEM.isDark(systemDark = false))
        assertEquals(false, ThemeMode.LIGHT.isDark(systemDark = true))
        assertEquals(true, ThemeMode.DARK.isDark(systemDark = false))
    }
}
