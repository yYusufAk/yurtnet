package io.github.yyusufak.yurtnet.net

import androidx.annotation.StringRes
import io.github.yyusufak.yurtnet.R

/** What the platform said to our request to suggest the open "GSBWIFI" network (API 29+). */
enum class SuggestionStatus {
    /** Newly added. On API 29+ the system may now ask the user once ("Allow suggested Wi-Fi networks?"). */
    ADDED,

    /** Already registered by an earlier tap: nothing to do. */
    ALREADY_ADDED,

    /** The user (or the system) does not allow this app's suggestions. The panel path still works. */
    DISALLOWED,

    /** Anything else (other platform error, SecurityException, API below 29). Never blocks the connect. */
    UNAVAILABLE,
}

/** Which system screen the app opens for the user. */
enum class JoinPanel {
    NONE,

    /** `Settings.Panel.ACTION_WIFI`: the Wi-Fi bottom sheet (API 29+). */
    WIFI_PANEL,

    /** `Settings.ACTION_WIFI_SETTINGS`: the full Wi-Fi settings page. */
    WIFI_SETTINGS,
}

/** What an explicit "Bağlan" tap has to do next. */
sealed interface ConnectStep {
    /** Already on the dorm network: the usual state-check-then-login flow. */
    data object Login : ConnectStep

    /**
     * Get onto GSBWIFI first. [enableDirectly]: turn Wi-Fi on ourselves (API 26-28 only; later releases forbid it).
     * [suggest]: register the open-network suggestion (API 29+). [panel]: what to open for the user.
     * [hint]: the one-line instruction shown while we wait.
     */
    data class Join(
        val enableDirectly: Boolean,
        val suggest: Boolean,
        val panel: JoinPanel,
        @StringRes val hint: Int,
    ) : ConnectStep
}

/**
 * Pure decision for the in-app Bağlan tap. Only the home screen's explicit tap calls it; the service, worker and
 * widget never open panels or wait for Wi-Fi.
 *
 * The panel is opened on API 29+ even when the suggestion was accepted: Android does not leave a connected saved
 * network for a suggestion, and cannot switch Wi-Fi on at all, so the user has to act once either way. The
 * suggestion's [SuggestionStatus] therefore never changes the step (a refused suggestion falls back to the panel
 * that is opened anyway).
 */
object ConnectPlanner {
    const val FIRST_API_WITHOUT_WIFI_TOGGLE = 29

    fun decide(onGsb: Boolean, wifiEnabled: Boolean, sdkInt: Int): ConnectStep {
        if (onGsb) return ConnectStep.Login
        val modern = sdkInt >= FIRST_API_WITHOUT_WIFI_TOGGLE
        return when {
            modern && !wifiEnabled -> ConnectStep.Join(
                enableDirectly = false, suggest = true, panel = JoinPanel.WIFI_PANEL, hint = R.string.join_hint_turn_on_wifi,
            )
            modern -> ConnectStep.Join(
                enableDirectly = false, suggest = true, panel = JoinPanel.WIFI_PANEL, hint = R.string.join_hint_pick_gsb,
            )
            !wifiEnabled -> ConnectStep.Join(
                enableDirectly = true, suggest = false, panel = JoinPanel.NONE, hint = R.string.join_hint_enabling,
            )
            else -> ConnectStep.Join(
                enableDirectly = false, suggest = false, panel = JoinPanel.WIFI_SETTINGS, hint = R.string.join_hint_pick_gsb,
            )
        }
    }

    /** API 26-28 only: `setWifiEnabled(true)` was refused, so the user switches Wi-Fi on in settings. */
    fun afterEnableFailed(step: ConnectStep.Join): ConnectStep.Join =
        step.copy(enableDirectly = false, panel = JoinPanel.WIFI_SETTINGS, hint = R.string.join_hint_turn_on_wifi)
}
