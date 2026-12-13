package io.github.yyusufak.yurtnet.update

import io.github.yyusufak.yurtnet.core.Release
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateCheckerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private val apk = ByteArray(5_000) { (it % 251).toByte() }
    private val apkHex = sha256(apk)

    @Before fun start() = server.start()

    @After fun stop() = server.shutdown()

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun checker(maxApkBytes: Long = 50L * 1024 * 1024, hosts: Set<String> = setOf(server.hostName)) =
        UpdateChecker(
            http = OkHttpClient(),
            apiBase = server.url("/").toString().trimEnd('/'),
            allowedHosts = hosts,
            httpsOnly = false,
            maxApkBytes = maxApkBytes,
        )

    private fun releaseJson(tag: String = "v1.1.0", apkPath: String = "/apk", sumsPath: String = "/sums", apkHost: String = server.hostName) = """
        {"tag_name":"$tag","draft":false,"prerelease":false,"assets":[
          {"name":"SHA256SUMS","browser_download_url":"${server.url(sumsPath)}"},
          {"name":"yurtnet-${tag.removePrefix("v")}.apk","browser_download_url":"${server.url(apkPath).toString().replace(server.hostName, apkHost)}"}
        ]}
    """.trimIndent()

    private fun sumsFor(tag: String = "v1.1.0", hex: String = apkHex) = "$hex  yurtnet-${tag.removePrefix("v")}.apk\n"

    private fun json(body: String) = MockResponse().setBody(body)

    private fun release() = Release("v1.1.0", server.url("/apk").toString(), apkHex)

    // --- check -------------------------------------------------------------------------------------------

    @Test fun noRepoYetIsQuiet() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"message":"Not Found"}"""))
        assertEquals(CheckResult.NoRelease, checker().check("0.1.0"))
        val req = server.takeRequest()
        assertEquals("/repos/yYusufAk/yurtnet/releases/latest", req.path)
        assertEquals("YurtNet-Updater", req.getHeader("User-Agent"))
        assertNull(req.getHeader("Cookie"))
        assertNull(req.getHeader("Authorization"))
    }

    @Test fun sameVersionIsUpToDateAndSumsAreNotFetched() = runTest {
        server.enqueue(json(releaseJson("v0.1.0")))
        assertEquals(CheckResult.UpToDate, checker().check("0.1.0"))
        assertEquals(1, server.requestCount)
    }

    @Test fun debugSuffixOfTheRunningBuildIsIgnored() = runTest {
        server.enqueue(json(releaseJson("v0.1.0")))
        assertEquals(CheckResult.UpToDate, checker().check("0.1.0-debug"))
        server.enqueue(json(releaseJson("v1.1.0")))
        server.enqueue(json(sumsFor()))
        assertTrue(checker().check("0.1.0-debug") is CheckResult.Available)
    }

    @Test fun olderRemoteIsUpToDate() = runTest {
        server.enqueue(json(releaseJson("v0.0.9")))
        assertEquals(CheckResult.UpToDate, checker().check("0.1.0"))
    }

    @Test fun newerRemoteGivesVerifiedReleaseInfo() = runTest {
        server.enqueue(json(releaseJson()))
        server.enqueue(json(sumsFor()))
        val r = checker().check("0.1.0")
        assertEquals(CheckResult.Available(release()), r)
        server.takeRequest()
        assertEquals("/sums", server.takeRequest().path)
    }

    @Test fun serverErrorIsFailedNotInvalid() = runTest {
        server.enqueue(MockResponse().setResponseCode(503))
        assertTrue(checker().check("0.1.0") is CheckResult.Failed)
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"message":"rate limit"}"""))
        assertTrue(checker().check("0.1.0") is CheckResult.Failed)
    }

    @Test fun releaseWithoutDigestOrApkIsInvalid() = runTest {
        server.enqueue(json(releaseJson()))
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(CheckResult.Invalid, checker().check("0.1.0"))
        server.enqueue(json(releaseJson()))
        server.enqueue(json("0".repeat(64) + "  yurtnet-9.9.9.apk\n"))
        assertEquals(CheckResult.Invalid, checker().check("0.1.0"))
        server.enqueue(json("not json"))
        assertEquals(CheckResult.Invalid, checker().check("0.1.0"))
    }

    @Test fun oversizedJsonIsRefused() = runTest {
        server.enqueue(json("x".repeat(2 * 1024 * 1024)))
        assertTrue(checker().check("0.1.0") is CheckResult.Failed)
    }

    @Test fun unknownHostIsNeverContacted() = runTest {
        val other = MockWebServer().apply { start() }
        try {
            val c = UpdateChecker(OkHttpClient(), other.url("/").toString().trimEnd('/'), setOf("example.invalid"), httpsOnly = false)
            assertTrue(c.check("0.1.0") is CheckResult.Failed)
            assertEquals(0, other.requestCount)
        } finally {
            other.shutdown()
        }
    }

    @Test fun plainHttpIsRefusedByDefault() = runTest {
        val c = UpdateChecker(OkHttpClient(), server.url("/").toString().trimEnd('/'), setOf(server.hostName))
        assertTrue(c.check("0.1.0") is CheckResult.Failed)
        assertEquals(0, server.requestCount)
    }

    // --- download ----------------------------------------------------------------------------------------

    @Test fun downloadsAndVerifies() = runTest {
        server.enqueue(MockResponse().setBody(Buffer().write(apk)))
        val dest = File(tmp.root, "yurtnet-1.1.0.apk")
        val r = checker().download(release(), dest)
        assertEquals(DownloadResult.Ready(dest), r)
        assertTrue(apk.contentEquals(dest.readBytes()))
        assertEquals(listOf("yurtnet-1.1.0.apk"), tmp.root.list()!!.toList())
        assertEquals("YurtNet-Updater", server.takeRequest().getHeader("User-Agent"))
    }

    @Test fun mismatchDeletesAndDoesNotInstall() = runTest {
        server.enqueue(MockResponse().setBody(Buffer().write(apk)))
        val dest = File(tmp.root, "yurtnet-1.1.0.apk")
        val r = checker().download(release().copy(sha256 = "0".repeat(64)), dest)
        assertEquals(DownloadResult.Mismatch, r)
        assertEquals(emptyList<String>(), tmp.root.list()!!.toList())
    }

    @Test fun existingVerifiedFileIsReusedWithoutNetwork() = runTest {
        val dest = File(tmp.root, "yurtnet-1.1.0.apk").apply { writeBytes(apk) }
        assertEquals(DownloadResult.Ready(dest), checker().download(release(), dest))
        assertEquals(0, server.requestCount)
    }

    @Test fun existingCorruptFileIsReplaced() = runTest {
        val dest = File(tmp.root, "yurtnet-1.1.0.apk").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        server.enqueue(MockResponse().setBody(Buffer().write(apk)))
        assertEquals(DownloadResult.Ready(dest), checker().download(release(), dest))
        assertTrue(apk.contentEquals(dest.readBytes()))
    }

    @Test fun declaredSizeOverTheCapIsRefusedBeforeReading() = runTest {
        server.enqueue(MockResponse().setBody(Buffer().write(apk)))
        val dest = File(tmp.root, "yurtnet-1.1.0.apk")
        assertEquals(DownloadResult.TooLarge, checker(maxApkBytes = 4_999).download(release(), dest))
        assertFalse(dest.exists())
        assertEquals(emptyList<String>(), tmp.root.list()!!.toList())
    }

    @Test fun undeclaredSizeOverTheCapStopsTheTransfer() = runTest {
        server.enqueue(MockResponse().setChunkedBody(Buffer().write(apk), 512))
        val dest = File(tmp.root, "yurtnet-1.1.0.apk")
        assertEquals(DownloadResult.TooLarge, checker(maxApkBytes = 3_000).download(release(), dest))
        assertEquals(emptyList<String>(), tmp.root.list()!!.toList())
    }

    @Test fun capIsFiftyMegabytes() {
        assertEquals(50L * 1024 * 1024, UpdateChecker.MAX_APK_BYTES)
    }

    @Test fun httpErrorOnDownloadThrowsAndLeavesNothing() = runTest {
        server.enqueue(MockResponse().setResponseCode(500))
        val dest = File(tmp.root, "yurtnet-1.1.0.apk")
        try {
            checker().download(release(), dest)
            org.junit.Assert.fail("expected IOException")
        } catch (e: IOException) {
            // expected
        }
        assertEquals(emptyList<String>(), tmp.root.list()!!.toList())
    }

    @Test fun redirectsStayInsideTheAllowedHosts() = runTest {
        // 127.0.0.1 is not in the allowed set ({localhost}); the redirect must not be followed.
        val blockedUrl = server.url("/elsewhere").toString().replace(server.hostName, "127.0.0.1")
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", blockedUrl))
        val dest = File(tmp.root, "yurtnet-1.1.0.apk")
        try {
            checker(hosts = setOf("localhost")).download(release().copy(apkUrl = server.url("/apk").toString().replace(server.hostName, "localhost")), dest)
            org.junit.Assert.fail("expected IOException")
        } catch (e: IOException) {
            // expected
        }
        assertEquals(1, server.requestCount)
    }

    @Test fun redirectToAnAllowedHostIsFollowed() = runTest {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", server.url("/signed?sig=1").toString()))
        server.enqueue(MockResponse().setBody(Buffer().write(apk)))
        val dest = File(tmp.root, "yurtnet-1.1.0.apk")
        assertEquals(DownloadResult.Ready(dest), checker().download(release(), dest))
        server.takeRequest()
        assertEquals("/signed?sig=1", server.takeRequest().path)
    }

    @Test fun redirectLoopEnds() = runTest {
        repeat(10) { server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", server.url("/apk").toString())) }
        try {
            checker().download(release(), File(tmp.root, "yurtnet-1.1.0.apk"))
            org.junit.Assert.fail("expected IOException")
        } catch (e: IOException) {
            // expected
        }
    }

    @Test fun apkOnAForeignHostIsRefused() = runTest {
        try {
            checker().download(release().copy(apkUrl = "http://evil.invalid/a.apk"), File(tmp.root, "x.apk"))
            org.junit.Assert.fail("expected IOException")
        } catch (e: IOException) {
            // expected
        }
        assertEquals(0, server.requestCount)
    }

    // --- policy constants --------------------------------------------------------------------------------

    @Test fun networkTargetsAreExactlyGithub() {
        assertEquals(
            setOf("api.github.com", "github.com", "release-assets.githubusercontent.com"),
            UpdateChecker.ALLOWED_HOSTS,
        )
        assertEquals("yYusufAk/yurtnet", UpdateChecker.REPO)
    }
}
