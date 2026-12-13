package io.github.yyusufak.yurtnet

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Wi-Fi one-tap connect works without location (a suggestion for a fixed SSID is not a scan), and the app never
 * reads SSIDs: no library may quietly add a location permission. Reads the MERGED manifest (ours plus every
 * library's) that Gradle passes in; the same rule is enforced for assemble/bundle/install by the
 * checkNoLocationPermission build task.
 */
class MergedManifestTest {
    private val locationPermissions = setOf(
        "android.permission.ACCESS_FINE_LOCATION",
        "android.permission.ACCESS_COARSE_LOCATION",
        "android.permission.ACCESS_BACKGROUND_LOCATION",
    )

    private fun permissions(path: String): List<String> =
        Regex("<uses-permission[^>]*android:name=\"([^\"]+)\"").findAll(File(path).readText()).map { it.groupValues[1] }.toList()

    @Test fun mergedManifestAsksForNoLocationPermission() {
        val path = System.getProperty("yurtnet.mergedManifest")
        assertTrue("Gradle did not pass the merged manifest path", path != null && File(path).isFile)
        val names = permissions(path)
        assertTrue("merged manifest has no permissions at all (wrong file?)", "android.permission.INTERNET" in names)
        assertTrue("Wi-Fi permissions are expected", "android.permission.CHANGE_WIFI_STATE" in names && "android.permission.ACCESS_WIFI_STATE" in names)
        val found = names.filter { it in locationPermissions }
        assertTrue("location permissions in the merged manifest: $found", found.isEmpty())
    }

    @Test fun ownManifestAsksForNoLocationPermission() {
        val names = permissions("src/main/AndroidManifest.xml")
        assertTrue(names.none { it in locationPermissions })
    }
}
