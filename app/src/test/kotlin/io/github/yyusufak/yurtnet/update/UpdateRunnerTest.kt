package io.github.yyusufak.yurtnet.update

import io.github.yyusufak.yurtnet.core.Release
import java.io.File
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateRunnerTest {
    @get:Rule val tmp = TemporaryFolder()

    private val release = Release("v1.1.0", "https://github.com/x/yurtnet-1.1.0.apk", "a".repeat(64))

    private class FakeSource(
        var check: suspend () -> CheckResult,
        var download: suspend (Release, File) -> DownloadResult = { _, f -> f.writeText("apk"); DownloadResult.Ready(f) },
    ) : UpdateSource {
        var downloads = 0
        override suspend fun check(localVersion: String) = check()
        override suspend fun download(release: Release, dest: File): DownloadResult {
            downloads++
            return download.invoke(release, dest)
        }
    }

    private val installed = mutableListOf<Pair<File, Release>>()
    private fun runner(source: FakeSource, install: (File, Release) -> Unit = { f, r -> installed += f to r }) =
        UpdateRunner(source, "0.1.0", tmp.root, install)

    @Test fun availableDownloadsAndHandsTheApkToTheInstaller() = runTest {
        val src = FakeSource({ CheckResult.Available(release) })
        assertEquals(UpdateOutcome.INSTALLING, runner(src).run())
        assertEquals(1, installed.size)
        assertEquals(File(tmp.root, "yurtnet-1.1.0.apk"), installed[0].first)
        assertEquals(release, installed[0].second)
    }

    @Test fun staleFilesOfOtherVersionsAreRemoved() = runTest {
        File(tmp.root, "yurtnet-1.0.0.apk").writeText("old")
        File(tmp.root, "yurtnet-1.1.0.apk.part").writeText("half")
        runner(FakeSource({ CheckResult.Available(release) })).run()
        assertEquals(listOf("yurtnet-1.1.0.apk"), tmp.root.list()!!.sorted())
    }

    @Test fun upToDateAndNoReleaseDoNothing() = runTest {
        for (r in listOf(CheckResult.UpToDate, CheckResult.NoRelease)) {
            val src = FakeSource({ r })
            assertEquals(UpdateOutcome.UP_TO_DATE, runner(src).run())
            assertEquals(0, src.downloads)
        }
        assertTrue(installed.isEmpty())
    }

    @Test fun invalidReleaseIsRejectedQuietly() = runTest {
        val src = FakeSource({ CheckResult.Invalid })
        assertEquals(UpdateOutcome.REJECTED, runner(src).run())
        assertEquals(0, src.downloads)
        assertTrue(installed.isEmpty())
    }

    @Test fun mismatchAndOversizeAreRejectedAndNeverInstalled() = runTest {
        for (d in listOf(DownloadResult.Mismatch, DownloadResult.TooLarge)) {
            val src = FakeSource({ CheckResult.Available(release) }, { _, _ -> d })
            assertEquals(UpdateOutcome.REJECTED, runner(src).run())
        }
        assertTrue(installed.isEmpty())
    }

    @Test fun networkTroubleIsRetryable() = runTest {
        assertEquals(UpdateOutcome.NETWORK_ERROR, runner(FakeSource({ CheckResult.Failed(IOException("down")) })).run())
        val src = FakeSource({ CheckResult.Available(release) }, { _, _ -> throw IOException("reset") })
        assertEquals(UpdateOutcome.NETWORK_ERROR, runner(src).run())
        assertTrue(installed.isEmpty())
    }

    @Test fun installerFailureIsNotRetriedAndFileIsDeleted() = runTest {
        val src = FakeSource({ CheckResult.Available(release) })
        val out = runner(src) { _, _ -> throw SecurityException("no") }.run()
        assertEquals(UpdateOutcome.FAILED, out)
        assertFalse(File(tmp.root, "yurtnet-1.1.0.apk").exists())
    }

    @Test fun passesTheRunningVersionToTheChecker() = runTest {
        var seen = ""
        val src = FakeSource({ CheckResult.UpToDate })
        val s = object : UpdateSource by src {
            override suspend fun check(localVersion: String): CheckResult { seen = localVersion; return CheckResult.UpToDate }
        }
        UpdateRunner(s, "0.1.0-debug", tmp.root) { _, _ -> }.run()
        assertEquals("0.1.0-debug", seen)
    }

    @Test fun outcomeNamesRoundTripThroughWorkData() {
        for (o in UpdateOutcome.entries) assertEquals(o, UpdateOutcome.parse(o.name))
        assertEquals(UpdateOutcome.FAILED, UpdateOutcome.parse(null))
        assertEquals(UpdateOutcome.FAILED, UpdateOutcome.parse("nonsense"))
    }
}
