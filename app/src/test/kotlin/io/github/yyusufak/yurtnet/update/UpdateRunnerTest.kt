package io.github.yyusufak.yurtnet.update

import io.github.yyusufak.yurtnet.core.Release
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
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
    private val remembered = mutableListOf<String>()

    private fun runner(
        source: FakeSource,
        manual: Boolean = false,
        failedTag: String? = null,
        install: (File, Release) -> Unit = { f, r -> installed += f to r },
    ) = UpdateRunner(source, "0.1.0", tmp.root, manual, { failedTag }, { remembered += it }, install)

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

    @Test fun aNewerReleaseIsReportedEvenWhenTheAutomaticRunSkipsIt() = runTest {
        val seen = mutableListOf<String?>()
        val skipped = runner(FakeSource({ CheckResult.Available(release) }), failedTag = "v1.1.0").apply { onAvailable = { seen += it } }
        assertEquals(UpdateOutcome.UP_TO_DATE, skipped.run())
        runner(FakeSource({ CheckResult.UpToDate })).apply { onAvailable = { seen += it } }.run()
        // An error says nothing about versions: what was known stays.
        runner(FakeSource({ CheckResult.Failed(IOException("x")) })).apply { onAvailable = { seen += it } }.run()
        assertEquals(listOf("v1.1.0", null), seen)
    }

    @Test fun upToDateAndNoReleaseDoNothing() = runTest {
        for ((r, outcome) in listOf(CheckResult.UpToDate to UpdateOutcome.UP_TO_DATE, CheckResult.NoRelease to UpdateOutcome.NO_RELEASE)) {
            val src = FakeSource({ r })
            assertEquals(outcome, runner(src).run())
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
        val out = runner(src, install = { _, _ -> throw SecurityException("no") }).run()
        assertEquals(UpdateOutcome.FAILED, out)
        assertFalse(File(tmp.root, "yurtnet-1.1.0.apk").exists())
    }

    @Test fun passesTheRunningVersionToTheChecker() = runTest {
        var seen = ""
        val src = FakeSource({ CheckResult.UpToDate })
        val s = object : UpdateSource by src {
            override suspend fun check(localVersion: String): CheckResult { seen = localVersion; return CheckResult.UpToDate }
        }
        UpdateRunner(s, "0.1.0-debug", tmp.root, install = { _, _ -> }).run()
        assertEquals("0.1.0-debug", seen)
    }

    @Test fun outcomeNamesRoundTripThroughWorkData() {
        for (o in UpdateOutcome.entries) assertEquals(o, UpdateOutcome.parse(o.name))
        assertEquals(UpdateOutcome.FAILED, UpdateOutcome.parse(null))
        assertEquals(UpdateOutcome.FAILED, UpdateOutcome.parse("nonsense"))
    }

    @Test fun automaticRunSkipsTheReleaseThatFailedToInstall() = runTest {
        val src = FakeSource({ CheckResult.Available(release) })
        assertEquals(UpdateOutcome.UP_TO_DATE, runner(src, failedTag = "v1.1.0").run())
        assertEquals(0, src.downloads)
        assertTrue(installed.isEmpty())
    }

    @Test fun aNewerReleaseThanTheFailedOneIsTried() = runTest {
        val src = FakeSource({ CheckResult.Available(release) })
        assertEquals(UpdateOutcome.INSTALLING, runner(src, failedTag = "v1.0.9").run())
        assertEquals(1, installed.size)
    }

    @Test fun manualRunIgnoresTheFailureMemory() = runTest {
        val src = FakeSource({ CheckResult.Available(release) })
        assertEquals(UpdateOutcome.INSTALLING, runner(src, manual = true, failedTag = "v1.1.0").run())
        assertEquals(1, src.downloads)
    }

    @Test fun missingInstallPermissionKeepsTheVerifiedFile() = runTest {
        val src = FakeSource({ CheckResult.Available(release) })
        val out = runner(src, install = { _, _ -> throw InstallPermissionNeededException() }).run()
        assertEquals(UpdateOutcome.PERMISSION_NEEDED, out)
        assertTrue(File(tmp.root, "yurtnet-1.1.0.apk").exists())
    }

    @Test fun rejectedByTheInstallerDeletesTheFile() = runTest {
        val src = FakeSource({ CheckResult.Available(release) })
        val out = runner(src, install = { _, _ -> throw UpdateRejectedException("other package") }).run()
        assertEquals(UpdateOutcome.REJECTED, out)
        assertFalse(File(tmp.root, "yurtnet-1.1.0.apk").exists())
    }

    @Test fun killedRunsPartFilesAreCleanedAtTheStartOfEveryRun() = runTest {
        File(tmp.root, "yurtnet-123.part").writeText("half")
        runner(FakeSource({ CheckResult.UpToDate })).run()
        assertEquals(emptyList<String>(), tmp.root.list()!!.toList())
    }

    @Test fun runsNeverOverlap() = runTest {
        val gate = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val first = FakeSource(
            { events += "check1"; CheckResult.Available(release) },
            { _, f -> events += "download1"; gate.await(); f.writeText("apk"); events += "download1-done"; DownloadResult.Ready(f) },
        )
        val second = FakeSource({ events += "check2"; CheckResult.UpToDate })
        val a = async { runner(first).run() }
        repeat(5) { yield() }
        val b = async { runner(second, manual = true).run() }
        repeat(5) { yield() }
        assertEquals(listOf("check1", "download1"), events) // the second run waits, it did not even ask GitHub
        gate.complete(Unit)
        awaitAll(a, b)
        assertEquals(listOf("check1", "download1", "download1-done", "check2"), events)
    }

    @Test fun installerRejectionIsRememberedSoTomorrowDoesNotDownloadAgain() = runTest {
        val src = FakeSource({ CheckResult.Available(release) })
        runner(src, install = { _, _ -> throw UpdateRejectedException("wrong package") }).run()
        assertEquals(listOf("v1.1.0"), remembered)
    }

    @Test fun otherFailuresAreNotRemembered() = runTest {
        val src = FakeSource({ CheckResult.Available(release) })
        runner(src, install = { _, _ -> throw SecurityException("no") }).run()
        runner(src, install = { _, _ -> throw InstallPermissionNeededException() }).run()
        runner(src).run()
        assertEquals(emptyList<String>(), remembered)
    }

    @Test fun apksOfInstalledOrOlderVersionsArePrunedAtRunStart() = runTest {
        for (n in listOf("yurtnet-0.1.0.apk", "yurtnet-0.0.9.apk", "yurtnet-0.1.apk", "yurtnet-1.1.0.apk", "notes.txt")) {
            File(tmp.root, n).writeText("x")
        }
        runner(FakeSource({ CheckResult.UpToDate })).run()
        assertEquals(listOf("notes.txt", "yurtnet-1.1.0.apk"), tmp.root.list()!!.sorted())
    }

    @Test fun pruneUsesTheVersionWithoutADebugSuffix() = runTest {
        File(tmp.root, "yurtnet-0.1.0.apk").writeText("x")
        UpdateRunner(FakeSource({ CheckResult.UpToDate }), "0.1.0-debug", tmp.root, install = { _, _ -> }).run()
        assertEquals(emptyList<String>(), tmp.root.list()!!.toList())
    }
}
