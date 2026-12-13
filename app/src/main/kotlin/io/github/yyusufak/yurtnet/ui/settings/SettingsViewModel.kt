package io.github.yyusufak.yurtnet.ui.settings

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.data.AppSettings
import io.github.yyusufak.yurtnet.data.ThemeSettings
import io.github.yyusufak.yurtnet.speed.SpeedPhase
import io.github.yyusufak.yurtnet.speed.SpeedResult
import io.github.yyusufak.yurtnet.ui.theme.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SpeedUiState {
    data object Idle : SpeedUiState
    data class Running(val phase: SpeedPhase) : SpeedUiState
    data class Done(val result: SpeedResult) : SpeedUiState
    data class Failed(@StringRes val message: Int) : SpeedUiState
}

data class SettingsUiState(
    val autoReconnect: Boolean = true,
    val autoConnectWhenClosed: Boolean = true,
    val quotaAlerts: Boolean = true,
    val autoUpdate: Boolean = true,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val speed: SpeedUiState = SpeedUiState.Idle,
)

/**
 * Settings switches (persisted by [AppSettings] and [ThemeSettings]) and the user-started speed test.
 * Turning auto-reconnect off needs nothing more here: the running reconnect service watches the setting and
 * ends itself. [speedTest] receives a callback for the phase it is in and throws on failure.
 */
class SettingsViewModel(
    private val appSettings: AppSettings,
    private val themeSettings: ThemeSettings,
    private val speedTest: suspend (onPhase: (SpeedPhase) -> Unit) -> SpeedResult,
) : ViewModel() {

    private val _ui = MutableStateFlow(SettingsUiState())
    val ui: StateFlow<SettingsUiState> = _ui.asStateFlow()

    private var speedJob: Job? = null

    init {
        viewModelScope.launch {
            try {
                combine(
                    appSettings.autoReconnect,
                    appSettings.autoConnectWhenClosed,
                    appSettings.quotaAlerts,
                    appSettings.autoUpdate,
                    themeSettings.mode,
                ) { reconnect, whenClosed, quota, update, theme ->
                    { s: SettingsUiState ->
                        s.copy(
                            autoReconnect = reconnect,
                            autoConnectWhenClosed = whenClosed,
                            quotaAlerts = quota,
                            autoUpdate = update,
                            theme = theme,
                        )
                    }
                }.collect { apply -> _ui.update(apply) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Unreadable settings: the screen keeps the defaults.
            }
        }
    }

    fun setAutoReconnect(enabled: Boolean) = persist { appSettings.setAutoReconnect(enabled) }
    fun setAutoConnectWhenClosed(enabled: Boolean) = persist { appSettings.setAutoConnectWhenClosed(enabled) }
    fun setQuotaAlerts(enabled: Boolean) = persist { appSettings.setQuotaAlerts(enabled) }
    fun setAutoUpdate(enabled: Boolean) = persist { appSettings.setAutoUpdate(enabled) }
    fun setTheme(mode: ThemeMode) = persist { themeSettings.set(mode) }

    private fun persist(write: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                write()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The switch keeps showing what is stored.
            }
        }
    }

    /** Starts the speed test; ignored while one runs, so a double tap cannot burn the quota twice. */
    fun startSpeedTest() {
        if (speedJob?.isActive == true) return
        _ui.update { it.copy(speed = SpeedUiState.Running(SpeedPhase.PING)) }
        speedJob = viewModelScope.launch {
            try {
                val result = speedTest { phase -> _ui.update { it.copy(speed = SpeedUiState.Running(phase)) } }
                _ui.update { it.copy(speed = SpeedUiState.Done(result)) }
            } catch (e: CancellationException) {
                _ui.update { it.copy(speed = SpeedUiState.Idle) }
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(speed = SpeedUiState.Failed(R.string.speed_failed)) }
            }
        }
    }

    fun cancelSpeedTest() {
        speedJob?.cancel()
        speedJob = null
        _ui.update { if (it.speed is SpeedUiState.Running) it.copy(speed = SpeedUiState.Idle) else it }
    }

    override fun onCleared() {
        speedJob?.cancel()
    }
}
