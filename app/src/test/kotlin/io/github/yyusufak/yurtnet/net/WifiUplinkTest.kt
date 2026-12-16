package io.github.yyusufak.yurtnet.net

import android.net.NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL
import android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET
import android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN
import android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED
import android.net.NetworkCapabilities.TRANSPORT_CELLULAR
import android.net.NetworkCapabilities.TRANSPORT_WIFI
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiUplinkTest {
    private fun uplink(transport: Int, vararg capabilities: Int) =
        isWifiUplink({ it == transport }, { it in capabilities })

    @Test fun connectedWifiCounts() {
        assertTrue(uplink(TRANSPORT_WIFI, NET_CAPABILITY_NOT_VPN, NET_CAPABILITY_INTERNET, NET_CAPABILITY_VALIDATED))
    }

    @Test fun captiveWifiThatIsNotValidatedYetCounts() {
        assertTrue(uplink(TRANSPORT_WIFI, NET_CAPABILITY_NOT_VPN, NET_CAPABILITY_INTERNET, NET_CAPABILITY_CAPTIVE_PORTAL))
    }

    /** Android lists the phone's own hotspot as a validated Wi-Fi network, without INTERNET and without DNS. */
    @Test fun thePhonesOwnHotspotDoesNotCount() {
        assertFalse(uplink(TRANSPORT_WIFI, NET_CAPABILITY_NOT_VPN, NET_CAPABILITY_VALIDATED))
    }

    @Test fun vpnOverWifiDoesNotCount() {
        assertFalse(uplink(TRANSPORT_WIFI, NET_CAPABILITY_INTERNET))
    }

    @Test fun mobileDataDoesNotCount() {
        assertFalse(uplink(TRANSPORT_CELLULAR, NET_CAPABILITY_NOT_VPN, NET_CAPABILITY_INTERNET))
    }
}
