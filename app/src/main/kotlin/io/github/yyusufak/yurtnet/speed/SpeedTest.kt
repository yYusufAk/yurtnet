package io.github.yyusufak.yurtnet.speed

import io.github.yyusufak.yurtnet.core.mbps
import io.github.yyusufak.yurtnet.core.medianMs
import io.github.yyusufak.yurtnet.core.serverTimeMs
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
 * Cloudflare's speed endpoints. It uses whatever network [http] uses (the app passes a client bound to the Wi-Fi network), and refuses
 * to talk to any host but [HOST]. Redirects are not followed, so a response can never lead elsewhere.
 * Never runs on its own: the user starts it, and cancelling the coroutine aborts the transfer in flight.
 *
 * Quota: the download stops at [DOWN_BYTES] even if the server sends more, and each transfer phase has a time
 * limit (20 s down, 15 s up). On a slow link a phase ends at its limit and the rate is computed from what was
 * actually moved, so the test neither fails after spending quota nor spends more than it has to; `usedMb`
 * reports the real volume.
 */
class SpeedTest(
    http: OkHttpClient,
    private val nanoTime: () -> Long = System::nanoTime,
    /** Clock for the per-phase time limits; separate from [nanoTime] so measuring and limiting stay independent. */
    private val limitClock: () -> Long = System::nanoTime,
    private val maxDownNanos: Long = MAX_DOWN_NANOS,
    private val maxUpNanos: Long = MAX_UP_NANOS,
) {

    internal val http: OkHttpClient = http.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        // A dropped connection must never silently re-send the 5 MB upload (or restart the download).
        .retryOnConnectionFailure(false)
        // The phases bound themselves (see MAX_DOWN_NANOS / MAX_UP_NANOS); a stall still trips the read timeout.
        // This is only a safety net, well above a phase limit plus one read timeout.
        .callTimeout(45, TimeUnit.SECONDS)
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
        val (upBytes, upNanos) = upload()
        SpeedResult(
            pingMs = medianMs(pings),
            downMbps = mbps(downBytes, downNanos),
            upMbps = mbps(upBytes, upNanos),
            usedMb = (downBytes + upBytes) / 1_000_000.0,
        )
    }

    /**
     * One round trip on the already open connection (the pool reuses it), minus the time the server reports it spent
     * on the request itself ([serverTimeMs]): without that the number was 20-30 ms above what a browser test shows.
     */
    private suspend fun ping(): Int {
        val t0 = nanoTime()
        val serverMs = execute(Request.Builder().url(downUrl(0)).build()) { response ->
            response.requireBody().bytes()
            serverTimeMs(response.headers("Server-Timing"))
        }
        return (((nanoTime() - t0) / 1_000_000).toInt() - serverMs).coerceAtLeast(1)
    }

    /**
     * Bytes received and the time the transfer took, counted from the response headers on. Stops at [DOWN_BYTES]
     * or when the time limit is up, whichever comes first, and drops the rest of the response.
     */
    private suspend fun download(): Pair<Long, Long> =
        execute(Request.Builder().url(downUrl(DOWN_BYTES)).build()) { response ->
            val t0 = nanoTime()
            val source = response.requireBody().source()
            val sink = Buffer()
            var total = 0L
            val deadline = limitClock() + maxDownNanos
            while (total < DOWN_BYTES && limitClock() < deadline) {
                val n = source.read(sink, minOf(CHUNK, DOWN_BYTES - total))
                if (n == -1L) break
                total += n
                sink.clear()
            }
            total to (nanoTime() - t0)
        }

    /**
     * Bytes sent and the time it took, from the first byte written to the server's answer. The body has no
     * declared length so it can end early at the time limit; each chunk is flushed so the count is what was
     * really handed to the socket.
     */
    private suspend fun upload(): Pair<Long, Long> {
        var sent = 0L
        var t0 = 0L
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = -1L
            override fun writeTo(sink: BufferedSink) {
                val chunk = ByteArray(CHUNK.toInt())
                sent = 0
                t0 = nanoTime()
                val deadline = limitClock() + maxUpNanos
                while (sent < UP_BYTES && limitClock() < deadline) {
                    val n = minOf(UP_BYTES - sent, chunk.size.toLong()).toInt()
                    sink.write(chunk, 0, n)
                    sink.flush()
                    sent += n
                }
            }
        }
        execute(Request.Builder().url(UP_URL.toHttpUrl()).post(body).build()) { it.requireBody().bytes() }
        return sent to (nanoTime() - t0)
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
        val MAX_DOWN_NANOS = TimeUnit.SECONDS.toNanos(20)
        val MAX_UP_NANOS = TimeUnit.SECONDS.toNanos(15)
    }
}
