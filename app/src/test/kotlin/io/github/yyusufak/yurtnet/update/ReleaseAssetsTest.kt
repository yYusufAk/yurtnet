package io.github.yyusufak.yurtnet.update

import io.github.yyusufak.yurtnet.BuildConfig
import io.github.yyusufak.yurtnet.core.ReleaseParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * Pins what `:app:packageGithubRelease` (app/build.gradle.kts) writes to what the updater reads: the asset name
 * `yurtnet-<versionName>.apk`, the tag `v<versionName>` and the `<sha256 hex>  <asset name>\n` line of SHA256SUMS.
 * If one side changes, this fails before a release the updater would reject can be published.
 */
class ReleaseAssetsTest {
    private val hex = "0123456789abcdef".repeat(4)

    private fun releaseJson(tag: String, apkName: String) = """
        {"tag_name":"$tag","draft":false,"prerelease":false,"assets":[
          {"name":"$apkName","browser_download_url":"https://github.com/yYusufAk/yurtnet/releases/download/$tag/$apkName"},
          {"name":"SHA256SUMS","browser_download_url":"https://github.com/yYusufAk/yurtnet/releases/download/$tag/SHA256SUMS"}]}
    """.trimIndent()

    @Test fun theUpdaterAcceptsTheAssetsThePackagingTaskWritesForTheCurrentVersion() {
        val versionName = BuildConfig.VERSION_NAME
        val tag = "v$versionName"
        val assetName = "yurtnet-$versionName.apk" // the name the Gradle task gives the file
        assertEquals(assetName, ReleaseParser.apkName(tag))
        val sums = "$hex  $assetName\n" // the line the Gradle task writes
        val release = ReleaseParser.parse(releaseJson(tag, assetName), sums)
        assertNotNull("the updater rejects the release the packaging task produces", release)
        assertEquals(hex, release!!.sha256)
        assertEquals(tag, release.tag)
    }

    @Test fun aRenamedOrMissingDigestLineIsRejected() {
        val tag = "v${BuildConfig.VERSION_NAME}"
        val assetName = "yurtnet-${BuildConfig.VERSION_NAME}.apk"
        // The unrenamed Gradle output and a sums file for another name are what the old README flow produced.
        assertEquals(null, ReleaseParser.parse(releaseJson(tag, "app-release.apk"), "$hex  app-release.apk\n"))
        assertEquals(null, ReleaseParser.parse(releaseJson(tag, assetName), "$hex  app-release.apk\n"))
    }
}
