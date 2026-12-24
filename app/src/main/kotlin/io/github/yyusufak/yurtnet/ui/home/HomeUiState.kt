package io.github.yyusufak.yurtnet.ui.home

import androidx.annotation.StringRes
import io.github.yyusufak.yurtnet.core.ActiveSession
import io.github.yyusufak.yurtnet.core.QuotaPackage

enum class Status { CONNECTED, LOGIN_REQUIRED, DEVICE_LIMIT, NOT_ON_GSB, SITE_CHANGED, UNREACHABLE, UNKNOWN }

/** Where the one-tap connect stands before it can log in: waiting for the user to join GSBWIFI, or gave up. */
enum class ConnectStage { IDLE, WAITING_FOR_GSB, TIMED_OUT }

/** One-shot UI events the view model cannot perform itself: system screens must be opened from the Activity. */
sealed interface HomeEffect {
    /** `Settings.Panel.ACTION_WIFI` (API 29+). */
    data object OpenWifiPanel : HomeEffect

    /** `Settings.ACTION_WIFI_SETTINGS`. */
    data object OpenWifiSettings : HomeEffect
}

/** What the big button does when tapped. It follows the displayed status: Kes exactly when the label says Kes. */
enum class PrimaryAction { CONNECT, DISCONNECT }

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
    /** The sessions holding the account's single device slot while the portal reports the device limit; null otherwise. */
    val deviceLimit: List<ActiveSession>? = null,
    val profiles: List<ProfileChoice> = emptyList(),
    val selectedProfileId: String? = null,
    val profilesLoadFailed: Boolean = false,
    /** True once the on-disk cache has been read (even if it was empty); the UI shows no empty-state before that. */
    val cacheLoaded: Boolean = false,
    /** True once the profile store has answered, so "add a profile" is not flashed while it is still loading. */
    val profilesLoaded: Boolean = false,
    /** Set when the portal refused this profile's password; whoever auto-connects must not retry it. */
    val wrongCredentialsProfileId: String? = null,
    /** Profiles locked for a wrong password (persistent: survives restarts until the password is updated). */
    val lockedProfiles: List<ProfileChoice> = emptyList(),
    /** The first-run "not official" notice is still to be shown. */
    val showDisclaimer: Boolean = false,
    /** It is time to ask for a GitHub star ([StarPrompt]); the screen shows the card only while connected. */
    val showStar: Boolean = false,
    /** The first two items of the meal on the home card; null until the menu was looked up, empty when there is none. */
    val menuLines: List<String>? = null,
    /** The home card shows breakfast rather than dinner. */
    val menuBreakfast: Boolean = false,
    /** The meal on the home card has a dish the user starred. */
    val menuFavorite: Boolean = false,
    val connectStage: ConnectStage = ConnectStage.IDLE,
    /** Instruction shown while [connectStage] is WAITING_FOR_GSB (what the user has to do in the Wi-Fi screen). */
    @StringRes val joinHint: Int? = null,
) {
    val primaryAction: PrimaryAction get() = if (status == Status.CONNECTED) PrimaryAction.DISCONNECT else PrimaryAction.CONNECT
}
