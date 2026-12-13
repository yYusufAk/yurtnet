package io.github.yyusufak.yurtnet.ui.home

import androidx.annotation.StringRes
import io.github.yyusufak.yurtnet.core.QuotaPackage

enum class Status { CONNECTED, LOGIN_REQUIRED, NOT_ON_GSB, SITE_CHANGED, UNKNOWN }

data class ProfileChoice(val id: String, val alias: String)

data class HomeUiState(
    val status: Status = Status.UNKNOWN,
    val quotas: List<QuotaPackage> = emptyList(),
    val updatedAtMs: Long? = null,
    val profileAlias: String? = null,
    val busy: Boolean = false,
    /** String resource of the message to show, if any. */
    @StringRes val message: Int? = null,
    /** Server-supplied text that goes with [message] (e.g. the portal's refusal reason). */
    val messageDetail: String? = null,
    val profiles: List<ProfileChoice> = emptyList(),
    val selectedProfileId: String? = null,
    val profilesLoadFailed: Boolean = false,
    /** Set when the portal refused this profile's password; whoever auto-connects must not retry it. */
    val wrongCredentialsProfileId: String? = null,
)
