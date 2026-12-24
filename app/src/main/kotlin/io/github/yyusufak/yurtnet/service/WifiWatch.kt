package io.github.yyusufak.yurtnet.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import io.github.yyusufak.yurtnet.net.isWifiUplink

/**
 * What the system is asked to wake us for. ConnectivityService tells registrations apart by the Intent alone
 * (filterEquals; the request code does not count), so each needs an [action] of its own: with equal Intents the
 * second registration silently replaces the first. Never change them.
 */
internal enum class Watch(val requestCode: Int, val action: String) {
    /** The phone joins a Wi-Fi network. */
    JOIN(17, "io.github.yyusufak.yurtnet.WIFI_JOINED"),

    /** Android finds a login page on the connected Wi-Fi: the portal session ended, or a new network wants a login. */
    PORTAL(18, "io.github.yyusufak.yurtnet.WIFI_PORTAL"),
}

/** The watches that do not match right now. One that does would fire at once, and the work it starts arms again: a loop. */
internal fun watchesToArm(wifiConnected: Boolean, captive: Boolean): Set<Watch> = buildSet {
    if (!wifiConnected) add(Watch.JOIN)
    if (!captive) add(Watch.PORTAL)
}

/**
 * Wakes the app when the phone joins a Wi-Fi network or its Wi-Fi asks for a login, even when no process of ours is
 * running. It registers PendingIntent network callbacks: the system keeps them after our process dies and delivers a
 * broadcast to [NetworkEventReceiver], which starts the process again.
 *
 * Each registration is ONE-SHOT: ConnectivityService releases it about 5 s after the broadcast (see
 * sendPendingIntentForRequest and onSendFinished in AOSP). The PendingIntent object lives on, so its existence says
 * nothing about the registration. That is why [arm] has to be called again after every event, when the service ends
 * (the Wi-Fi is gone then, so [Watch.JOIN] can be armed) and at boot, app update and app start.
 *
 * On a network that already matches a watch cannot be armed ([watchesToArm]); the periodic check of
 * [AutoLoginWorker] covers what is left (e.g. leaving a cafe's login page for the dorm).
 *
 * Registering again with an equal PendingIntent REPLACES the earlier registration, so [arm] may be called freely.
 */
object WifiWatch {
    /** Whether this process armed [Watch.PORTAL] and no event came since. False in a fresh process: arming again is harmless. */
    @Volatile
    var portalArmed = false
        private set

    /**
     * FLAG_IMMUTABLE with an explicit component. Immutable means the system cannot add extras to the Intent on
     * Android 12+ (no EXTRA_NETWORK, no callback type), and we accept that on purpose: the receiver only enqueues
     * [AutoLoginWorker], which finds the GSB network itself ([io.github.yyusufak.yurtnet.net.GsbDetector]) and
     * never trusts the intent's content. A mutable PendingIntent would be a needless risk (and the platform
     * requires one of the two flags on API 31+).
     */
    private fun pendingIntent(context: Context, watch: Watch): PendingIntent = PendingIntent.getBroadcast(
        context,
        watch.requestCode,
        Intent(context, NetworkEventReceiver::class.java).setAction(watch.action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Any Wi-Fi that is not a VPN. A captive (not yet validated) network matches [Watch.JOIN] too: no VALIDATED required. */
    private fun request(watch: Watch): NetworkRequest = NetworkRequest.Builder()
        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        .apply { if (watch == Watch.PORTAL) addCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) }
        .build()

    /** An event arrived: that registration is used up. */
    fun onFired() {
        portalArmed = false
    }

    /**
     * Registers every watch that would not fire at once. False when the system refuses (too many requests, no
     * permission): closed-app login then only has the 15-minute fallback.
     */
    @Suppress("DEPRECATION") // allNetworks: see WifiNetworks.all
    fun arm(context: Context): Boolean {
        val app = context.applicationContext
        val cm = app.getSystemService(ConnectivityManager::class.java)
        return try {
            val wifi = cm.allNetworks.mapNotNull(cm::getNetworkCapabilities)
                .filter { isWifiUplink(it::hasTransport, it::hasCapability) }
            val captive = wifi.any { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) }
            for (watch in watchesToArm(wifi.isNotEmpty(), captive)) {
                if (watch == Watch.PORTAL) portalArmed = true // before the call: an event right after it wins
                cm.registerNetworkCallback(request(watch), pendingIntent(app, watch))
            }
            true
        } catch (e: RuntimeException) { // SecurityException, ConnectivityManager.TooManyRequestsException
            portalArmed = false
            false
        }
    }

    fun unregister(context: Context) {
        val app = context.applicationContext
        val cm = app.getSystemService(ConnectivityManager::class.java)
        portalArmed = false
        for (watch in Watch.entries) {
            val pending = pendingIntent(app, watch)
            try {
                cm.unregisterNetworkCallback(pending)
            } catch (e: RuntimeException) {
                // Not registered, or nothing sensible left to do: the worker checks the setting anyway.
            }
            pending.cancel()
        }
    }
}
