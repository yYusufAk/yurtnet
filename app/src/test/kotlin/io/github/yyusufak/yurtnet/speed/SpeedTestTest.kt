package io.github.yyusufak.yurtnet.speed

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.blackholeSink
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SpeedTestTest {

    /** Answers like Cloudflare: `__down?bytes=N` with N bytes, `__up` after swallowing the body. */
    private class FakeServer(var code: Int = 200) : Interceptor {
        val urls = mutableListOf<String>()
        var uploaded = 0L

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            urls += request.url.toString()
            val body = request.body
            if (body != null) {
                val sink = blackholeSink().buffer()
                body.writeTo(sink)
                sink.flush()
                uploaded += body.contentLength()
            }
            val n = request.url.queryParameter("bytes")?.toInt() ?: 0
            return Response.Builder()
                .request(request).protocol(Protocol.HTTP_1_1).code(code).message("x")
                .body(ByteArray(n).toResponseBody())
                .build()
        }
    }

    /** Every measured transfer takes exactly 0.5 s: the clock moves 0.5 s per reading pair. */
    private fun steppingClock(): () -> Long {
        var t = 0L
        var reads = 0
        return { if (reads++ % 2 == 1) t += 500_000_000L; t }
    }

    private fun client(vararg i: Interceptor) =
        OkHttpClient.Builder().apply { i.forEach { addInterceptor(it) } }.build()

    @Test fun measuresPingDownAndUpload() = runBlocking {
        val server = FakeServer()
        val result = SpeedTest(client(server), steppingClock()).run()
        assertEquals(500, result.pingMs)
        assertEquals(20_000_000 * 8 / 1e6 / 0.5, result.downMbps, 1e-6) // 320
        assertEquals(5_000_000 * 8 / 1e6 / 0.5, result.upMbps, 1e-6) // 80
        assertEquals(25.0, result.usedMb, 1e-9)
        assertEquals(5_000_000L, server.uploaded)
    }

    @Test fun requestsOnlyTheCloudflareSpeedEndpoints() = runBlocking {
        val server = FakeServer()
        SpeedTest(client(server)).run()
        assertEquals(
            List(5) { "https://speed.cloudflare.com/__down?bytes=0" } +
                "https://speed.cloudflare.com/__down?bytes=20000000" +
                "https://speed.cloudflare.com/__up",
            server.urls,
        )
    }

    @Test fun reportsPhasesInOrder() = runBlocking {
        val phases = mutableListOf<SpeedPhase>()
        SpeedTest(client(FakeServer())).run { phases += it }
        assertEquals(listOf(SpeedPhase.PING, SpeedPhase.DOWNLOAD, SpeedPhase.UPLOAD), phases)
    }

    @Test fun serverErrorFailsWithIoException() = runBlocking {
        try {
            SpeedTest(client(FakeServer(code = 503))).run()
            fail("expected IOException")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("503"))
        }
    }

    @Test fun redirectToAnotherHostIsNeverFollowed() = runBlocking {
        val hosts = mutableListOf<String>()
        val redirecting = Interceptor { chain ->
            hosts += chain.request().url.host
            Response.Builder()
                .request(chain.request()).protocol(Protocol.HTTP_1_1).code(302).message("Found")
                .header("Location", "https://evil.example/x").body("".toResponseBody()).build()
        }
        try {
            SpeedTest(client(redirecting)).run()
            fail("expected IOException")
        } catch (e: IOException) {
            // A 302 is not a 200.
        }
        assertEquals(setOf("speed.cloudflare.com"), hosts.toSet())
    }

    @Test fun cancellingAbortsTheTransferInFlight() = runBlocking {
        val entered = CountDownLatch(1)
        val aborted = CountDownLatch(1)
        val hanging = Interceptor { chain ->
            entered.countDown()
            // Stand-in for a socket read stuck on a dead link; OkHttp's cancel() is what ends it.
            while (!chain.call().isCanceled()) Thread.sleep(5)
            aborted.countDown()
            throw IOException("Canceled")
        }
        val job = launch(Dispatchers.Default) { SpeedTest(client(hanging)).run() }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        job.cancel()
        assertTrue("call was not cancelled", aborted.await(5, TimeUnit.SECONDS))
        withTimeout(5_000) { job.join() }
        assertTrue(job.isCancelled)
    }

    @Test fun cancellationIsNotReportedAsIoFailure() = runBlocking {
        val entered = CountDownLatch(1)
        val hanging = Interceptor { chain ->
            entered.countDown()
            while (!chain.call().isCanceled()) Thread.sleep(5)
            throw IOException("Canceled")
        }
        var caught: Throwable? = null
        val job = launch(Dispatchers.Default) {
            try {
                SpeedTest(client(hanging)).run()
            } catch (e: Throwable) {
                caught = e
                throw e
            }
        }
        entered.await(5, TimeUnit.SECONDS)
        job.cancel()
        job.join()
        assertTrue(caught is CancellationException)
        assertFalse(caught is IOException)
    }
}
