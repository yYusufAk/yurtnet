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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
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
    /** [failed]: a newer version is there but was not installed; the screens then offer the download page too. */
    data class Done(@StringRes val message: Int, val failed: Boolean = false) : UpdateUiState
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
 * "check for updates now" work and reports how it ended; [installFailed] fires when the install it started then ended
 * without installing (success needs no message: the app is replaced).
 */
class SettingsViewModel(
    private val appSettings: AppSettings,
    private val themeSettings: ThemeSettings,
    private val speedTest: suspend (onPhase: (SpeedPhase) -> Unit) -> SpeedResult,
    private val checkUpdate: suspend (onDownloading: () -> Unit) -> UpdateOutcome,
    private val installFailed: Flow<Unit> = emptyFlow(),
) : ViewModel() {

    private val _ui = MutableStateFlow(SettingsUiState())
    val ui: StateFlow<SettingsUiState> = _ui.asStateFlow()

    private var speedJob: Job? = null
    private var updateJob: Job? = null

    /** The install started by the running check already failed (its result can overtake the check's own answer). */
    private var installEnded = false

    init {
        viewModelScope.launch {
            installFailed.collect {
                installEnded = true
                _ui.update { if (it.update == INSTALLING) it.copy(update = INSTALL_FAILED) else it }
            }
        }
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
        installEnded = false
        _ui.update { it.copy(update = UpdateUiState.Running) }
        updateJob = viewModelScope.launch {
            val done = try {
                when (checkUpdate { _ui.update { it.copy(update = UpdateUiState.Downloading) } }) {
                    UpdateOutcome.UP_TO_DATE -> UpdateUiState.Done(R.string.update_check_up_to_date)
                    UpdateOutcome.INSTALLING -> if (installEnded) INSTALL_FAILED else INSTALLING
                    UpdateOutcome.REJECTED -> UpdateUiState.Done(R.string.update_check_rejected)
                    UpdateOutcome.PERMISSION_NEEDED -> UpdateUiState.Done(R.string.update_check_permission)
                    UpdateOutcome.NETWORK_ERROR, UpdateOutcome.NO_RELEASE, UpdateOutcome.FAILED -> UpdateUiState.Done(R.string.update_check_failed)
                }
            } catch (e: CancellationException) {
                _ui.update { it.copy(update = UpdateUiState.Idle) }
                throw e
            } catch (e: Exception) {
                UpdateUiState.Done(R.string.update_check_failed)
            }
            _ui.update { it.copy(update = done) }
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

    private companion object {
        val INSTALLING = UpdateUiState.Done(R.string.update_check_installing)
        val INSTALL_FAILED = UpdateUiState.Done(R.string.update_install_failed, failed = true)
    }
}
