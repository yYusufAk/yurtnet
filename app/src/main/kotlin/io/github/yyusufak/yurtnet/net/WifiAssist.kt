package io.github.yyusufak.yurtnet.net

import android.content.Context
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build

/**
 * The few Wi-Fi manager calls the one-tap connect needs, behind an interface so the view model stays testable.
 * Only the home screen's explicit Bağlan tap holds one; the service, worker and widget never get it.
 */
interface WifiAssist {
    val sdkInt: Int
    fun isWifiEnabled(): Boolean

    /** API 26-28 only: switch Wi-Fi on. False when the platform refused. */
    fun enableWifi(): Boolean

    /** API 29+: register the open "GSBWIFI" suggestion; idempotent. Never throws. */
    fun suggestGsb(): SuggestionStatus
}

/**
 * Permissions: CHANGE_WIFI_STATE (setWifiEnabled on API 26-28, addNetworkSuggestions on 29+) and ACCESS_WIFI_STATE
 * (isWifiEnabled). Both are normal permissions granted at install. No location permission is needed: a suggestion
 * for a fixed SSID is not a scan and the SSID of the current connection is never read.
 */
class AndroidWifiAssist(context: Context) : WifiAssist {
    private val wifi: WifiManager? = context.applicationContext.getSystemService(WifiManager::class.java)

    override val sdkInt: Int get() = Build.VERSION.SDK_INT

    override fun isWifiEnabled(): Boolean = try {
        wifi?.isWifiEnabled == true
    } catch (e: SecurityException) {
        false
    }

    @Suppress("DEPRECATION") // deprecated from API 29, where it is not used (the planner only asks below 29).
    override fun enableWifi(): Boolean {
        if (Build.VERSION.SDK_INT >= ConnectPlanner.FIRST_API_WITHOUT_WIFI_TOGGLE) return false
        return try {
            wifi?.setWifiEnabled(true) == true
        } catch (e: SecurityException) {
            false
        }
    }

    override fun suggestGsb(): SuggestionStatus {
        if (Build.VERSION.SDK_INT < ConnectPlanner.FIRST_API_WITHOUT_WIFI_TOGGLE) return SuggestionStatus.UNAVAILABLE
        val manager = wifi ?: return SuggestionStatus.UNAVAILABLE
        return try {
            // Open network, so no passphrase. Never WifiNetworkSpecifier: that makes an app-only network without
            // internet for other apps.
            val suggestion = WifiNetworkSuggestion.Builder().setSsid(GSB_SSID).build()
            when (manager.addNetworkSuggestions(listOf(suggestion))) {
                WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS -> SuggestionStatus.ADDED
                WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_DUPLICATE -> SuggestionStatus.ALREADY_ADDED
                WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_APP_DISALLOWED -> SuggestionStatus.DISALLOWED
                else -> SuggestionStatus.UNAVAILABLE
            }
        } catch (e: Exception) {
            SuggestionStatus.UNAVAILABLE
        }
    }

    companion object {
        const val GSB_SSID = "GSBWIFI"
    }
}
