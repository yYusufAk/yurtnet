package io.github.yyusufak.yurtnet.ui.reset

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.PortalApi
import io.github.yyusufak.yurtnet.core.ResetResult
import io.github.yyusufak.yurtnet.data.ProfileStore
import io.github.yyusufak.yurtnet.net.PortalGate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TC_LENGTH = 11

data class ResetUiState(
    val username: String = "",
    val busy: Boolean = false,
    @StringRes val message: Int? = null,
    /** The portal's own wording for a refusal. */
    val detail: String? = null,
    /** Bumped on success: the screen then empties its password fields. */
    val doneVersion: Int = 0,
)

/** "Şifremi unuttum": sends the portal's reset form and keeps the saved profile in step. Passwords are never held here. */
class ResetViewModel(
    private val portal: suspend () -> PortalApi?,
    private val store: suspend () -> ProfileStore,
    private val gate: PortalGate,
    private val onPasswordEdited: suspend (String) -> Unit,
) : ViewModel() {
    private val _ui = MutableStateFlow(ResetUiState())
    val ui: StateFlow<ResetUiState> = _ui.asStateFlow()

    fun onOpen() {
        _ui.update { it.copy(message = null, detail = null) }
        viewModelScope.launch {
            val profiles = store()
            val tc = profiles.profiles.value.firstOrNull { it.id == profiles.selectedId.value }?.tc ?: return@launch
            _ui.update { if (it.username.isEmpty()) it.copy(username = tc) else it }
        }
    }

    fun setUsername(input: String) {
        _ui.update { it.copy(username = input.filter { c -> c in '0'..'9' }.take(TC_LENGTH)) }
    }

    fun submit(temporary: String, new: String, again: String) {
        val username = _ui.value.username
        if (_ui.value.busy) return
        val problem = when {
            username.length != TC_LENGTH || temporary.isBlank() || new.isBlank() -> R.string.reset_fill
            new != again -> R.string.reset_mismatch
            else -> null
        }
        if (problem != null) {
            _ui.update { it.copy(message = problem, detail = null) }
            return
        }
        _ui.update { it.copy(busy = true, message = null, detail = null) }
        viewModelScope.launch {
            val result = gate.withPortal { portal()?.resetPassword(username, temporary.trim(), new) }
            when (result) {
                null, is ResetResult.Error -> finish(R.string.reset_not_sent)
                is ResetResult.Rejected -> finish(R.string.reset_refused, result.message.ifBlank { null })
                ResetResult.Unconfirmed -> finish(R.string.reset_unconfirmed)
                ResetResult.Success -> {
                    val message = save(username, new)
                    _ui.update { it.copy(busy = false, message = message, doneVersion = it.doneVersion + 1) }
                }
            }
        }
    }

    private fun finish(@StringRes message: Int, detail: String? = null) {
        _ui.update { it.copy(busy = false, message = message, detail = detail) }
    }

    /** The message for a successful reset, after writing the new password to every profile of that number. */
    private suspend fun save(username: String, new: String): Int {
        val profiles = store()
        val mine = profiles.profiles.value.filter { it.tc == username }
        if (mine.isEmpty()) return R.string.reset_done
        for (profile in mine) {
            if (!profiles.update(profile.id, profile.alias, new)) return R.string.reset_save_failed
            onPasswordEdited(profile.id)
        }
        return R.string.reset_done_saved
    }
}
