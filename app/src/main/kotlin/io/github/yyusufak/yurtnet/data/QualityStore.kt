package io.github.yyusufak.yurtnet.data

import io.github.yyusufak.yurtnet.core.Bucket
import io.github.yyusufak.yurtnet.core.QualityLog
import io.github.yyusufak.yurtnet.core.Sample
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * The connection-quality history: 5-minute [Bucket]s for the last 7 days in one JSON file (`quality.json`).
 * It never leaves the phone. Samples collect in memory and reach the disk at most every [flushIntervalMs]
 * (and on [flush], which the service calls when it stops); every file operation runs on Dispatchers.IO under
 * one mutex. The file is read lazily on first use, so constructing the store costs nothing. A corrupt or
 * unexpected file counts as empty and is replaced by the next write; a failed write keeps the data in memory
 * and is retried at the next interval.
 */
class QualityStore(
    private val file: File,
    /** Wall-clock milliseconds, like the sample timestamps. */
    private val clock: () -> Long = System::currentTimeMillis,
    private val flushIntervalMs: Long = FLUSH_INTERVAL_MS,
) {
    private val mutex = Mutex()
    private var stored: List<Bucket>? = null
    private val pending = ArrayList<Sample>()
    private var lastFlushMs = 0L
    private var dirty = false

    suspend fun record(sample: Sample) = mutex.withLock {
        load()
        pending += sample
        if (clock() - lastFlushMs >= flushIntervalMs) flushLocked()
    }

    /** Writes what is waiting in memory now (the service stopping, for instance). Never throws. */
    suspend fun flush() = mutex.withLock {
        load()
        flushLocked()
    }

    /** Everything known, oldest first: the stored slices plus the samples not yet written, minus the expired. */
    suspend fun buckets(): List<Bucket> = mutex.withLock {
        val base = load()
        QualityLog.prune(QualityLog.merge(base, QualityLog.bucketize(pending)), clock())
    }

    /** "Geçmişi sil": forgets the history in memory and on disk. */
    suspend fun clear() = mutex.withLock {
        stored = emptyList()
        pending.clear()
        dirty = false
        withContext(Dispatchers.IO) {
            file.delete()
            File(file.absolutePath + ".tmp").delete()
        }
    }

    /** Reads the file once. Must run under [mutex]. */
    private suspend fun load(): List<Bucket> {
        stored?.let { return it }
        val read = withContext(Dispatchers.IO) { readFile() }
        stored = read
        lastFlushMs = clock() // the first write comes one interval after the first use
        return read
    }

    private suspend fun flushLocked() {
        lastFlushMs = clock()
        if (pending.isEmpty() && !dirty) return
        val merged = QualityLog.prune(
            QualityLog.merge(stored.orEmpty(), QualityLog.bucketize(pending)),
            clock(),
        )
        stored = merged
        pending.clear()
        dirty = true
        try {
            withContext(Dispatchers.IO) { writeFile(merged) }
            dirty = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Disk full or similar: the data stays in memory, the next interval tries again.
        }
    }

    private fun writeFile(list: List<Bucket>) {
        val arr = JSONArray()
        list.forEach { b ->
            val o = JSONObject().put("s", b.startMs).put("c", b.count).put("f", b.failures)
            b.medianMs?.let { o.put("m", it) }
            b.p90Ms?.let { o.put("p", it) }
            arr.put(o)
        }
        val json = JSONObject().put("v", 1).put("buckets", arr)
        file.absoluteFile.parentFile?.mkdirs()
        val tmp = File(file.absolutePath + ".tmp")
        tmp.writeText(json.toString())
        if (!tmp.renameTo(file)) {
            file.delete()
            check(tmp.renameTo(file)) { "rename failed" }
        }
    }

    private fun readFile(): List<Bucket> = try {
        if (!file.isFile) {
            emptyList()
        } else {
            val arr = JSONObject(file.readText()).getJSONArray("buckets")
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val count = o.getInt("c")
                val failures = o.getInt("f")
                require(count >= 0 && failures in 0..count)
                Bucket(
                    startMs = o.getLong("s"),
                    count = count,
                    failures = failures,
                    medianMs = o.optInt("m", -1).takeIf { it >= 0 },
                    p90Ms = o.optInt("p", -1).takeIf { it >= 0 },
                )
            }.sortedBy { it.startMs }
        }
    } catch (e: Exception) {
        emptyList() // corrupt or not ours: start over
    }

    companion object {
        const val FLUSH_INTERVAL_MS = 5 * 60_000L
    }
}
