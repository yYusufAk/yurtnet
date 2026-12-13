package io.github.yyusufak.yurtnet.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest

/**
 * Wakes the app when the phone joins (or leaves) a Wi-Fi network, even when no process of ours is running.
 *
 * It registers a PendingIntent network callback: unlike a [ConnectivityManager.NetworkCallback] the system keeps
 * it (in system_server) after our process dies and delivers a broadcast to [NetworkEventReceiver], which starts
 * the process again. The registration does NOT survive a reboot (hence [BootReceiver]), an app update (hence
 * MY_PACKAGE_REPLACED) or a force stop.
 *
 * Registering again with an equal PendingIntent (same operation type, request code and an Intent that is
 * `filterEquals`) REPLACES the earlier registration: ConnectivityManager documents that a PendingIntent
 * registration is identified by the PendingIntent, and ConnectivityService removes the existing request for an
 * equal PendingIntent before adding the new one. So [register] is idempotent. A side effect to keep in mind: the
 * system then delivers an event for the networks that already match, so [register] must never be called from the
 * work an event starts (that would make an endless loop of events); only app start and boot do.
 */
object WifiWatch {
    /** Stable: the registration is identified by it, so it must never change between app versions. */
    private const val REQUEST_CODE = 17

    /**
     * FLAG_IMMUTABLE with an explicit component. Immutable means the system cannot add extras to the Intent on
     * Android 12+ (no EXTRA_NETWORK, no callback type), and we accept that on purpose: the receiver only enqueues
     * [AutoLoginWorker], which finds the GSB network itself ([io.github.yyusufak.yurtnet.net.GsbDetector]) and
     * never trusts the intent's content. A mutable PendingIntent would be a needless risk (and the platform
     * requires one of the two flags on API 31+).
     */
    private fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, NetworkEventReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Any Wi-Fi that is not a VPN. A captive (not yet validated) network matches too: no INTERNET/VALIDATED required. */
    private fun request(): NetworkRequest = NetworkRequest.Builder()
        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        .build()

    /** False when the system refuses (too many requests, no permission): closed-app login then only has the fallback. */
    fun register(context: Context): Boolean = try {
        val app = context.applicationContext
        app.getSystemService(ConnectivityManager::class.java).registerNetworkCallback(request(), pendingIntent(app))
        true
    } catch (e: RuntimeException) { // SecurityException, ConnectivityManager.TooManyRequestsException
        false
    }

    fun unregister(context: Context) {
        val app = context.applicationContext
        val pending = pendingIntent(app)
        try {
            app.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(pending)
        } catch (e: IllegalArgumentException) {
            // Not registered (never, or the phone rebooted since).
        } catch (e: RuntimeException) {
            // Nothing sensible left to do: the worker checks the setting anyway.
        }
        pending.cancel()
    }
}
