package io.github.yyusufak.yurtnet.speed

import io.github.yyusufak.yurtnet.core.mbps
import io.github.yyusufak.yurtnet.core.medianMs
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.Buffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class SpeedResult(val pingMs: Int, val downMbps: Double, val upMbps: Double, val usedMb: Double)

enum class SpeedPhase { PING, DOWNLOAD, UPLOAD }

/**
 * Measures ping (median of [PING_COUNT] tiny requests), download ([DOWN_BYTES]) and upload ([UP_BYTES]) against
 * Cloudflare's speed endpoints. It uses whatever network [http] uses (the phone's current default), and refuses
 * to talk to any host but [HOST]. Redirects are not followed, so a response can never lead elsewhere.
 * Never runs on its own: the user starts it, and cancelling the coroutine aborts the transfer in flight.
 */
class SpeedTest(http: OkHttpClient, private val nanoTime: () -> Long = System::nanoTime) {

    private val http: OkHttpClient = http.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        // 20 MB on a slow link takes longer than the portal client's 20 s call limit; a stall still trips the read timeout.
        .callTimeout(2, TimeUnit.MINUTES)
        .addInterceptor { chain ->
            if (chain.request().url.host != HOST) throw IOException("Blocked host")
            chain.proceed(chain.request())
        }
        .build()

    /** Throws [IOException] when the network or the server fails; [CancellationException] when cancelled. */
    suspend fun run(onPhase: (SpeedPhase) -> Unit = {}): SpeedResult = withContext(Dispatchers.IO) {
        onPhase(SpeedPhase.PING)
        val pings = List(PING_COUNT) { ping() }
        onPhase(SpeedPhase.DOWNLOAD)
        val (downBytes, downNanos) = download()
        onPhase(SpeedPhase.UPLOAD)
        val upNanos = upload()
        SpeedResult(
            pingMs = medianMs(pings),
            downMbps = mbps(downBytes, downNanos),
            upMbps = mbps(UP_BYTES, upNanos),
            usedMb = (downBytes + UP_BYTES) / 1_000_000.0,
        )
    }

    private suspend fun ping(): Int {
        val t0 = nanoTime()
        execute(Request.Builder().url(downUrl(0)).build()) { it.requireBody().bytes() }
        return ((nanoTime() - t0) / 1_000_000).toInt()
    }

    /** Bytes received and the time the transfer took, counted from the response headers on. */
    private suspend fun download(): Pair<Long, Long> =
        execute(Request.Builder().url(downUrl(DOWN_BYTES)).build()) { response ->
            val t0 = nanoTime()
            val source = response.requireBody().source()
            val sink = Buffer()
            var total = 0L
            while (true) {
                val n = source.read(sink, CHUNK)
                if (n == -1L) break
                total += n
                sink.clear()
            }
            total to (nanoTime() - t0)
        }

    private suspend fun upload(): Long {
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = UP_BYTES
            override fun writeTo(sink: BufferedSink) {
                val chunk = ByteArray(CHUNK.toInt())
                var left = UP_BYTES
                while (left > 0) {
                    val n = minOf(left, chunk.size.toLong()).toInt()
                    sink.write(chunk, 0, n)
                    left -= n
                }
            }
        }
        val t0 = nanoTime()
        execute(Request.Builder().url(UP_URL.toHttpUrl()).post(body).build()) { it.requireBody().bytes() }
        return nanoTime() - t0
    }

    /**
     * Runs the (blocking) call so that cancelling the coroutine cancels the call: the handler fires from the
     * cancelling thread even while this one is blocked in the socket read.
     */
    private suspend fun <T> execute(request: Request, read: (Response) -> T): T =
        suspendCancellableCoroutine { cont ->
            val call: Call = http.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            try {
                val value = call.execute().use { response ->
                    if (response.code != 200) throw IOException("HTTP ${response.code}")
                    read(response)
                }
                cont.resume(value)
            } catch (e: Exception) {
                cont.resumeWithException(e)
            }
        }

    private fun Response.requireBody() = body ?: throw IOException("Empty response")

    private fun downUrl(bytes: Long): HttpUrl = "$DOWN_URL?bytes=$bytes".toHttpUrl()

    companion object {
        const val HOST = "speed.cloudflare.com"
        const val DOWN_URL = "https://$HOST/__down"
        const val UP_URL = "https://$HOST/__up"
        const val DOWN_BYTES = 20_000_000L
        const val UP_BYTES = 5_000_000L
        const val PING_COUNT = 5
        private const val CHUNK = 64L * 1024
    }
}
