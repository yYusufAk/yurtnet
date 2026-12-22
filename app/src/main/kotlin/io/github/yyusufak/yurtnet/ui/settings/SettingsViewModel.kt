package io.github.yyusufak.yurtnet.ui.settings

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.QuotaAlerts
import io.github.yyusufak.yurtnet.data.AppSettings
import io.github.yyusufak.yurtnet.data.ThemeSettings
import io.github.yyusufak.yurtnet.speed.SpeedPhase
import io.github.yyusufak.yurtnet.speed.SpeedResult
import io.github.yyusufak.yurtnet.update.UpdateOutcome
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

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Running : UpdateUiState
    /** A newer version was found and its APK is on its way. */
    data object Downloading : UpdateUiState
    data class Done(@StringRes val message: Int) : UpdateUiState
}

data class SettingsUiState(
    val autoReconnect: Boolean = true,
    val autoConnectWhenClosed: Boolean = true,
    val quotaAlerts: Boolean = true,
    val quotaAlertGb: Int = QuotaAlerts.DEFAULT_THRESHOLD_GB,
    val autoUpdate: Boolean = true,
    /** The system refused a background start of the service: closed-app login only checks every 15 minutes. */
    val backgroundRestricted: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val speed: SpeedUiState = SpeedUiState.Idle,
    val update: UpdateUiState = UpdateUiState.Idle,
) {
    /** Closed-app login needs both switches (see AppSettings.closedAppAutoLogin). */
    val closedAppAutoLogin: Boolean get() = autoReconnect && autoConnectWhenClosed
}

/**
 * Settings switches (persisted by [AppSettings] and [ThemeSettings]) and the user-started speed test.
 * Turning auto-reconnect off needs nothing more here: the running reconnect service watches the setting and
 * ends itself, and AppContainer.startClosedAppAutoLoginSync follows both auto-login switches (register or
 * unregister the Wi-Fi watch, drop the 15-minute fallback) for as long as the process lives. [speedTest] receives a callback for the phase it is in and throws on failure. [checkUpdate] runs the
 * "check for updates now" work and reports how it ended.
 */
class SettingsViewModel(
    private val appSettings: AppSettings,
    private val themeSettings: ThemeSettings,
    private val speedTest: suspend (onPhase: (SpeedPhase) -> Unit) -> SpeedResult,
    private val checkUpdate: suspend (onDownloading: () -> Unit) -> UpdateOutcome,
) : ViewModel() {

    private val _ui = MutableStateFlow(SettingsUiState())
    val ui: StateFlow<SettingsUiState> = _ui.asStateFlow()

    private var speedJob: Job? = null
    private var updateJob: Job? = null

    init {
        viewModelScope.launch {
            try {
                appSettings.quotaAlertGb.collect { gb -> _ui.update { it.copy(quotaAlertGb = gb) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Unreadable settings: the default stays selected.
            }
        }
        viewModelScope.launch {
            try {
                combine(
                    appSettings.autoReconnect,
                    appSettings.autoConnectWhenClosed,
                    appSettings.quotaAlerts,
                    appSettings.autoUpdate,
                    combine(themeSettings.mode, appSettings.backgroundRestricted) { theme, restricted -> theme to restricted },
                ) { reconnect, whenClosed, quota, update, (theme, restricted) ->
                    { s: SettingsUiState ->
                        s.copy(
                            autoReconnect = reconnect,
                            autoConnectWhenClosed = whenClosed,
                            quotaAlerts = quota,
                            autoUpdate = update,
                            backgroundRestricted = restricted,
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
    fun setQuotaAlertGb(gb: Int) = persist { appSettings.setQuotaAlertGb(gb) }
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

    /** "Güncellemeleri şimdi denetle"; ignored while a check runs. The work itself outlives a left screen. */
    fun checkForUpdates() {
        if (updateJob?.isActive == true) return
        _ui.update { it.copy(update = UpdateUiState.Running) }
        updateJob = viewModelScope.launch {
            val message = try {
                when (checkUpdate { _ui.update { it.copy(update = UpdateUiState.Downloading) } }) {
                    UpdateOutcome.UP_TO_DATE -> R.string.update_check_up_to_date
                    UpdateOutcome.INSTALLING -> R.string.update_check_installing
                    UpdateOutcome.REJECTED -> R.string.update_check_rejected
                    UpdateOutcome.PERMISSION_NEEDED -> R.string.update_check_permission
                    UpdateOutcome.NETWORK_ERROR, UpdateOutcome.NO_RELEASE, UpdateOutcome.FAILED -> R.string.update_check_failed
                }
            } catch (e: CancellationException) {
                _ui.update { it.copy(update = UpdateUiState.Idle) }
                throw e
            } catch (e: Exception) {
                R.string.update_check_failed
            }
            _ui.update { it.copy(update = UpdateUiState.Done(message)) }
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
