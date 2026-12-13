package io.github.yyusufak.yurtnet.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.PortalApi
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.data.Profile
import io.github.yyusufak.yurtnet.data.ProfileSource
import io.github.yyusufak.yurtnet.data.StateCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Home screen state. The first value comes from the on-disk cache, never from the network.
 *
 * [portal] yields a client bound to the GSB Wi-Fi network, or null when we are not on it; a null result ends
 * the action without any request. [profiles] is a suspend getter because the profile store is built off the
 * main thread. [onGsbConfirmed] fires whenever a portal client was obtained, i.e. we are on GSB Wi-Fi.
 * With [checkOnStart] the screen verifies the connection once when it is created (opening the app is a user
 * action); later [refresh] calls are throttled to the site's 5-minute update interval.
 */
class HomeViewModel(
    private val portal: suspend () -> PortalApi?,
    private val profiles: suspend () -> ProfileSource,
    private val cache: StateCache,
    private val clock: () -> Long,
    private val onGsbConfirmed: () -> Unit = {},
    checkOnStart: Boolean = true,
) : ViewModel() {

    private val _ui = MutableStateFlow(HomeUiState(busy = checkOnStart))
    val ui: StateFlow<HomeUiState> = _ui.asStateFlow()

    private var busyJob: Job? = null

    init {
        viewModelScope.launch { observeProfiles() }
        if (checkOnStart) {
            busyJob = viewModelScope.launch {
                try {
                    loadCache()
                    check()
                } finally {
                    _ui.update { it.copy(busy = false) }
                }
            }
        } else {
            viewModelScope.launch { loadCache() }
        }
    }

    fun connect() = exclusive {
        val api = gsbApi() ?: return@exclusive
        val profile = selectedProfile()
        if (profile == null) {
            _ui.update { it.copy(message = R.string.msg_add_profile_first) }
            return@exclusive
        }
        when (val result = api.login(profile.tc, profile.password)) {
            LoginResult.Success -> {
                _ui.update { it.copy(wrongCredentialsProfileId = null) }
                apply(api.state())
            }
            is LoginResult.WrongCredentials -> _ui.update {
                it.copy(message = R.string.msg_wrong_password, wrongCredentialsProfileId = profile.id)
            }
            is LoginResult.Rejected -> _ui.update {
                it.copy(message = R.string.msg_login_rejected, messageDetail = result.message.ifBlank { null })
            }
            is LoginResult.Error -> _ui.update { it.copy(message = R.string.msg_connect_failed) }
        }
    }

    fun disconnect() = exclusive {
        val api = gsbApi() ?: return@exclusive
        if (api.logout()) {
            apply(api.state())
        } else {
            _ui.update { it.copy(message = R.string.msg_disconnect_failed) }
        }
    }

    /** Re-reads the portal unless the cached state is younger than 5 minutes; [force] skips that check. */
    fun refresh(force: Boolean = false) = exclusive {
        if (!force) {
            val last = cache.last().first()
            if (last != null && !cache.isStale(last.second, clock())) return@exclusive
        }
        check()
    }

    fun selectProfile(id: String) {
        viewModelScope.launch { profiles().select(id) }
    }

    /** Runs [block] unless another action is in flight, so double taps cannot send two logins. */
    private fun exclusive(block: suspend () -> Unit) {
        if (busyJob?.isActive == true) return
        _ui.update { it.copy(busy = true, message = null, messageDetail = null) }
        busyJob = viewModelScope.launch {
            try {
                block()
            } finally {
                _ui.update { it.copy(busy = false) }
            }
        }
    }

    private suspend fun check() {
        val api = gsbApi() ?: return
        apply(api.state())
    }

    private suspend fun gsbApi(): PortalApi? {
        val api = try {
            portal()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (api == null) {
            _ui.update { it.copy(status = Status.NOT_ON_GSB, message = R.string.msg_not_on_gsb) }
            return null
        }
        onGsbConfirmed()
        return api
    }

    private suspend fun apply(state: PortalState) {
        when (state) {
            is PortalState.LoggedIn -> {
                val now = clock()
                _ui.update { it.copy(status = Status.CONNECTED, quotas = state.quotas, updatedAtMs = now) }
                try {
                    cache.save(state, now)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A cache that cannot be written only costs the instant start next time.
                }
            }
            PortalState.LoginRequired -> _ui.update { it.copy(status = Status.LOGIN_REQUIRED) }
            is PortalState.Unknown -> _ui.update {
                it.copy(status = Status.SITE_CHANGED, message = R.string.msg_site_changed)
            }
        }
    }

    private suspend fun loadCache() {
        val last = try {
            cache.last().first()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return
        _ui.update { it.copy(quotas = last.first.quotas, updatedAtMs = last.second) }
    }

    private suspend fun selectedProfile(): Profile? {
        val source = profiles()
        val id = source.selectedId.value
        return source.profiles.value.firstOrNull { it.id == id }
    }

    private suspend fun observeProfiles() {
        val source = profiles()
        combine(source.profiles, source.selectedId, source.loadFailed) { list, selected, failed ->
            val choices = list.map { ProfileChoice(it.id, it.alias) }
            Triple(choices, selected, failed)
        }.collect { (choices, selected, failed) ->
            _ui.update {
                it.copy(
                    profiles = choices,
                    selectedProfileId = selected,
                    profileAlias = choices.firstOrNull { c -> c.id == selected }?.alias,
                    profilesLoadFailed = failed,
                )
            }
        }
    }
}
