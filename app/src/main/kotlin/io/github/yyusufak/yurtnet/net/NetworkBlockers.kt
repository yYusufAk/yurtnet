package io.github.yyusufak.yurtnet.net

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build

/** A phone setting that commonly keeps the dorm's login page from opening. */
enum class NetworkBlocker {
    /**
     * Android's "Private DNS" set to a provider. The portal's name exists only on the dorm's own DNS, so a public
     * resolver answers "no such host". (The default "Automatic" mode falls back to the dorm's DNS and is fine.)
     */
    PRIVATE_DNS,

    /** A VPN is up: it may route or resolve the portal's private address elsewhere. */
    VPN,
}

/** Which [NetworkBlocker]s are switched on right now. Reads system state only; never throws. */
fun networkBlockers(cm: ConnectivityManager?): Set<NetworkBlocker> {
    if (cm == null) return emptySet()
    val found = mutableSetOf<NetworkBlocker>()
    try {
        @Suppress("DEPRECATION") // allNetworks: the only way to see networks other than the default one
        for (network in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(network) ?: continue
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> found += NetworkBlocker.VPN
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                    cm.getLinkProperties(network)?.privateDnsServerName != null -> found += NetworkBlocker.PRIVATE_DNS
            }
        }
    } catch (e: RuntimeException) {
        // A ROM that refuses the query: no warning is better than a crash.
    }
    return found
}
