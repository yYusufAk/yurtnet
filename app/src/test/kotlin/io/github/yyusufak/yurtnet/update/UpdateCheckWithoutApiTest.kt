package io.github.yyusufak.yurtnet.update

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class UpdateCheckWithoutApiTest {
    private val server = MockWebServer()
    private val digest = "a".repeat(64)

    @Before fun start() = server.start()
    @After fun stop() = server.shutdown()

    private fun checker(): UpdateChecker {
        val base = server.url("/").toString().trimEnd('/')
        return UpdateChecker(OkHttpClient(), apiBase = base, webBase = base, allowedHosts = setOf(server.hostName), httpsOnly = false)
    }

    @Test fun aNewerVersionComesFromTheSumsFileAlone() = runTest {
        server.enqueue(MockResponse().setBody("$digest  yurtnet-1.2.0.apk\n"))
        val result = checker().check("1.0.0") as CheckResult.Available
        assertEquals("v1.2.0", result.release.tag)
        assertEquals(digest, result.release.sha256)
        assertEquals(server.url("/yYusufAk/yurtnet/releases/download/v1.2.0/yurtnet-1.2.0.apk").toString(), result.release.apkUrl)
        assertEquals("/yYusufAk/yurtnet/releases/latest/download/SHA256SUMS", server.takeRequest().path)
        assertEquals(1, server.requestCount)
    }

    @Test fun theSameVersionIsUpToDate() = runTest {
        server.enqueue(MockResponse().setBody("$digest  yurtnet-1.0.0.apk\n"))
        assertEquals(CheckResult.UpToDate, checker().check("1.0.0"))
    }

    @Test fun anUnreadableSumsFileFallsBackToTheApi() = runTest {
        server.enqueue(MockResponse().setBody("<html>login</html>"))
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(CheckResult.NoRelease, checker().check("1.0.0"))
        server.takeRequest()
        assertEquals("/repos/yYusufAk/yurtnet/releases/latest", server.takeRequest().path)
    }
}
