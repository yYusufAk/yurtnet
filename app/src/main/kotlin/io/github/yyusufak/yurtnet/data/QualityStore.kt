package io.github.yyusufak.yurtnet.data

import io.github.yyusufak.yurtnet.core.Bucket
import io.github.yyusufak.yurtnet.core.QualityLog
import io.github.yyusufak.yurtnet.core.Sample
import java.io.File
import java.io.IOException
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
    /** Reads the file's text; replaceable so tests can make reading fail. */
    private val readText: (File) -> String = { it.readText() },
    /** Whether the path is a regular file; replaceable for tests (a stat can fail transiently). */
    private val isFile: (File) -> Boolean = { it.isFile },
) {
    private val mutex = Mutex()
    private var stored: List<Bucket>? = null
    private val pending = ArrayList<Sample>()
    private var lastFlushMs = 0L
    private var dirty = false

    /** The file exists but could not be read (I/O error): it must not be overwritten until a read succeeds. */
    private var unreadable = false

    suspend fun record(sample: Sample) = mutex.withLock {
        load()
        pending += sample
        // While the file cannot be read nothing is written: keep memory bounded (the newest samples win).
        if (unreadable && pending.size > MAX_PENDING_WHILE_UNREADABLE) {
            pending.subList(0, pending.size - MAX_PENDING_WHILE_UNREADABLE).clear()
        }
        // A clock that went backwards (clock() < lastFlushMs) would otherwise postpone the write indefinitely.
        val sinceFlush = clock() - lastFlushMs
        if (sinceFlush < 0 || sinceFlush >= flushIntervalMs) flushLocked()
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

    /**
     * "Geçmişi sil": forgets the history in memory and on disk. Throws when the file cannot be removed (the
     * memory is cleared anyway, so the screen is empty, but the caller must say that the file is still there).
     */
    suspend fun clear() = mutex.withLock {
        stored = emptyList()
        pending.clear()
        dirty = false
        unreadable = false
        withContext(Dispatchers.IO) {
            File(file.absolutePath + ".tmp").delete()
            check(!file.exists() || file.delete()) { "could not delete ${file.name}" }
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
        if (unreadable) {
            // Try the read again; while it fails the file stays untouched and the data stays in memory.
            val again = withContext(Dispatchers.IO) { readFile() }
            if (unreadable) return
            stored = QualityLog.merge(again, stored.orEmpty())
        }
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

    /**
     * Sets [unreadable] for an I/O error (the file may be fine: keep it), and moves a file that is there but
     * not ours or corrupt aside to `quality.json.bad` (the next write must not silently destroy it).
     */
    private fun readFile(): List<Bucket> {
        unreadable = false
        if (!file.exists()) return emptyList() // nothing there yet: writing is fine
        if (!isFile(file)) {
            unreadable = true // something is there that we cannot treat as our file: never overwrite it
            return emptyList()
        }
        val text = try {
            readText(file)
        } catch (e: IOException) {
            unreadable = true
            return emptyList()
        }
        return try {
            parse(text)
        } catch (e: Exception) {
            val bad = File(file.absolutePath + ".bad")
            bad.delete()
            file.renameTo(bad) // best effort; if it fails the next write replaces the file
            emptyList()
        }
    }

    private fun parse(text: String): List<Bucket> {
        val arr = JSONObject(text).getJSONArray("buckets")
        return (0 until arr.length()).map { i ->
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

    companion object {
        const val FLUSH_INTERVAL_MS = 5 * 60_000L
        const val MAX_PENDING_WHILE_UNREADABLE = 2_000
    }
}
