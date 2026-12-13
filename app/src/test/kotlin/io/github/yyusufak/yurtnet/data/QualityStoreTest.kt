package io.github.yyusufak.yurtnet.data

import io.github.yyusufak.yurtnet.core.Bucket
import io.github.yyusufak.yurtnet.core.QualityLog
import io.github.yyusufak.yurtnet.core.Sample
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class QualityStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private val min = 60_000L
    private val day = 24 * 3_600_000L
    private var now = 100 * day
    private fun file() = File(tmp.root, "quality.json")
    private fun store(f: File = file()) = QualityStore(f, clock = { now })

    @Test fun readsBackWhatWasRecordedBeforeAnyWrite() = runTest {
        val s = store()
        s.record(Sample(now, 40))
        s.record(Sample(now + 1_000, null))
        val b = s.buckets().single()
        assertEquals(2, b.count)
        assertEquals(1, b.failures)
        assertEquals(40, b.medianMs)
        assertFalse("nothing is written before the interval", file().exists())
    }

    @Test fun writesToDiskOnlyAfterFiveMinutes() = runTest {
        val s = store()
        s.record(Sample(now, 40)) // first record also starts the interval
        now += 4 * min
        s.record(Sample(now, 50))
        assertFalse(file().exists())
        now += 2 * min
        s.record(Sample(now, 60))
        assertTrue(file().exists())
        val reopened = store().buckets()
        assertEquals(3, reopened.sumOf { it.count })
    }

    @Test fun flushWritesAndANewStoreReadsIt() = runTest {
        val s = store()
        s.record(Sample(now, 30))
        s.flush()
        assertTrue(file().exists())
        val b = store().buckets().single()
        assertEquals(30, b.medianMs)
        assertEquals(1, b.count)
    }

    @Test fun flushWithNothingNewDoesNotTouchTheFile() = runTest {
        val s = store()
        s.flush()
        assertFalse(file().exists())
    }

    @Test fun corruptFileStartsEmptyAndIsReplacedOnNextWrite() = runTest {
        file().writeText("{not json")
        val s = store()
        assertTrue(s.buckets().isEmpty())
        s.record(Sample(now, 20))
        s.flush()
        assertEquals(1, store().buckets().single().count)
    }

    @Test fun wrongShapeStartsEmpty() = runTest {
        file().writeText("""{"v":1,"buckets":"nope"}""")
        assertTrue(store().buckets().isEmpty())
    }

    @Test fun bucketsOlderThanSevenDaysAreDropped() = runTest {
        val s = store()
        s.record(Sample(now - 8 * day, 10))
        s.record(Sample(now, 20))
        s.flush()
        val b = store().buckets()
        assertEquals(1, b.size)
        assertEquals(20, b.single().medianMs)
    }

    @Test fun samplesFromTheSameBucketMergeAcrossFlushes() = runTest {
        val s = store()
        val t = (now / QualityLog.BUCKET_MS) * QualityLog.BUCKET_MS
        s.record(Sample(t, 30))
        s.flush()
        s.record(Sample(t + 1_000, 50))
        val b = s.buckets().single()
        assertEquals(2, b.count)
        assertEquals(40, b.medianMs)
    }

    @Test fun clearForgetsMemoryAndFile() = runTest {
        val s = store()
        s.record(Sample(now, 30))
        s.flush()
        s.clear()
        assertTrue(s.buckets().isEmpty())
        assertFalse(file().exists())
        assertTrue(store().buckets().isEmpty())
    }

    @Test fun roundTripKeepsNullLatencies() = runTest {
        val s = store()
        s.record(Sample(now, null))
        s.flush()
        val b: Bucket = store().buckets().single()
        assertEquals(1, b.failures)
        assertEquals(null, b.medianMs)
        assertEquals(null, b.p90Ms)
    }

    @Test fun clockSetBackStillFlushes() = runTest {
        val s = store()
        s.record(Sample(now, 20))
        now -= 1 * min // the clock was set back a little: the first sample must survive, not be pruned as future
        s.record(Sample(now, 30))
        assertTrue("a backwards clock must not postpone the write forever", file().exists())
        assertEquals("both samples survive", 2, store().buckets().sumOf { it.count })
    }

    @Test fun bucketsFromTheFutureAreDropped() = runTest {
        val s = store()
        s.record(Sample(now + 30 * day, 10)) // wrong clock earlier
        s.record(Sample(now, 20))
        assertEquals(1, s.buckets().size)
        s.flush()
        assertEquals(1, store().buckets().size)
    }

    @Test fun corruptFileIsMovedAsideNotDestroyed() = runTest {
        file().writeText("{not json")
        val s = store()
        assertTrue(s.buckets().isEmpty())
        val bad = File(tmp.root, "quality.json.bad")
        assertTrue(bad.exists())
        assertEquals("{not json", bad.readText())
        assertFalse(file().exists())
    }

    @Test fun unreadableFileIsNotOverwrittenUntilAReadSucceeds() = runTest {
        // A good history on disk.
        val first = store()
        first.record(Sample(now, 20))
        first.flush()
        val before = file().readText()

        var failing = true
        val s = QualityStore(file(), clock = { now }, readText = { if (failing) throw java.io.IOException("busy") else it.readText() })
        s.record(Sample(now + 1_000, 40))
        s.flush()
        assertEquals("the file stays untouched while it cannot be read", before, file().readText())
        assertEquals(1, s.buckets().sumOf { it.count }) // memory still has the new sample

        failing = false
        s.flush()
        assertEquals(2, store().buckets().sumOf { it.count }) // old history and new sample both survive
    }

    @Test fun existingFileThatFailsTheFileCheckIsNotOverwritten() = runTest {
        val first = store()
        first.record(Sample(now, 20))
        first.flush()
        val before = file().readText()

        var statFails = true
        val s = QualityStore(file(), clock = { now }, isFile = { !statFails && it.isFile })
        s.record(Sample(now + 1_000, 40))
        s.flush()
        assertEquals(before, file().readText())

        statFails = false
        s.flush()
        assertEquals(2, store().buckets().sumOf { it.count })
    }

    @Test fun pendingSamplesAreCappedWhileTheFileIsUnreadable() = runTest {
        file().writeText("{}") // exists
        val s = QualityStore(file(), clock = { now }, readText = { throw java.io.IOException("busy") })
        repeat(2_500) { s.record(Sample(now + it, 10)) }
        assertEquals(QualityStore.MAX_PENDING_WHILE_UNREADABLE, s.buckets().sumOf { it.count })
    }

    @Test fun clearFailsLoudlyWhenTheFileCannotBeRemoved() = runTest {
        val dir = tmp.newFolder("quality.json")
        File(dir, "child").writeText("x") // a non-empty directory cannot be deleted
        val s = QualityStore(dir, clock = { now })
        s.record(Sample(now, 20))
        var failed = false
        try { s.clear() } catch (e: IllegalStateException) { failed = true }
        assertTrue(failed)
        assertTrue(s.buckets().isEmpty())
    }

    @Test fun unwritableFileKeepsDataInMemory() = runTest {
        val dirAsFile = tmp.newFolder("quality.json") // a directory where the file should go: every write fails
        val s = QualityStore(dirAsFile, clock = { now })
        s.record(Sample(now, 20))
        s.flush() // must not throw
        assertEquals(1, s.buckets().single().count)
    }
}
