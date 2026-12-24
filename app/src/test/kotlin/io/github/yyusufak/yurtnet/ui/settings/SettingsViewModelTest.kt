package io.github.yyusufak.yurtnet.ui.settings

import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.data.AppSettings
import io.github.yyusufak.yurtnet.data.MemoryDataStore
import io.github.yyusufak.yurtnet.data.ThemeSettings
import io.github.yyusufak.yurtnet.speed.SpeedPhase
import io.github.yyusufak.yurtnet.speed.SpeedResult
import io.github.yyusufak.yurtnet.ui.theme.ThemeMode
import io.github.yyusufak.yurtnet.update.UpdateOutcome
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private val result = SpeedResult(18, 92.4, 31.0, 25.0)
    private val store = MemoryDataStore()

    // `speed` stays last so that `vm { ... }` keeps meaning the speed test.
    private fun vm(
        update: suspend () -> UpdateOutcome = { UpdateOutcome.UP_TO_DATE },
        installFailed: Flow<Unit> = emptyFlow(),
        speed: suspend ((SpeedPhase) -> Unit) -> SpeedResult = { result },
    ) = SettingsViewModel(AppSettings(store), ThemeSettings(store), speed, { _ -> update() }, installFailed)

    private fun TestScope.settle() = advanceUntilIdle()

    @Test fun defaultsAreOnAndSystemTheme() = runTest {
        val v = vm(); settle()
        val s = v.ui.value
        assertTrue(s.autoReconnect && s.autoConnectWhenClosed && s.quotaAlerts && s.autoUpdate)
        assertEquals(ThemeMode.SYSTEM, s.theme)
        assertEquals(SpeedUiState.Idle, s.speed)
    }

    @Test fun switchesPersistAndShowInState() = runTest {
        val v = vm(); settle()
        v.setAutoReconnect(false); v.setAutoConnectWhenClosed(false); v.setQuotaAlerts(false); v.setAutoUpdate(false)
        v.setTheme(ThemeMode.DARK)
        settle()
        val s = v.ui.value
        assertFalse(s.autoReconnect || s.autoConnectWhenClosed || s.quotaAlerts || s.autoUpdate)
        assertEquals(ThemeMode.DARK, s.theme)
        // What the reconnect service and later tasks read.
        assertFalse(AppSettings(store).autoReconnect.first())
        assertFalse(AppSettings(store).quotaAlerts.first())
        assertFalse(AppSettings(store).autoConnectWhenClosed.first())
        assertEquals(ThemeMode.DARK, ThemeSettings(store).mode.first())
    }

    @Test fun backgroundRestrictionShowsOnlyWhileClosedAppLoginIsOn() = runTest {
        val v = vm(); settle()
        assertFalse(v.ui.value.backgroundRestricted)
        AppSettings(store).setBackgroundRestricted(true)
        settle()
        assertTrue(v.ui.value.backgroundRestricted) // "Arka plan kısıtlı: 15 dk'da bir kontrol"
        assertTrue(v.ui.value.closedAppAutoLogin)
        v.setAutoConnectWhenClosed(false); settle()
        assertFalse(v.ui.value.closedAppAutoLogin) // the screen hides the note, the sync drops the fallback
        v.setAutoConnectWhenClosed(true); v.setAutoReconnect(false); settle()
        assertFalse(v.ui.value.closedAppAutoLogin)
    }

    @Test fun savedValuesAreLoadedIntoANewViewModel() = runTest {
        AppSettings(store).setQuotaAlerts(false)
        ThemeSettings(store).set(ThemeMode.LIGHT)
        val v = vm(); settle()
        assertFalse(v.ui.value.quotaAlerts)
        assertEquals(ThemeMode.LIGHT, v.ui.value.theme)
    }

    @Test fun speedTestStartsOnlyOnRequest() = runTest {
        var runs = 0
        val v = vm { runs++; result }
        settle()
        assertEquals(0, runs)
        assertEquals(SpeedUiState.Idle, v.ui.value.speed)
    }

    @Test fun speedTestWalksThroughPhasesToResult() = runTest {
        val seen = mutableListOf<SpeedUiState>()
        lateinit var v: SettingsViewModel
        v = vm { onPhase ->
            onPhase(SpeedPhase.PING); seen += v.ui.value.speed
            onPhase(SpeedPhase.DOWNLOAD); seen += v.ui.value.speed
            onPhase(SpeedPhase.UPLOAD); seen += v.ui.value.speed
            result
        }
        settle()
        v.startSpeedTest()
        assertEquals(SpeedUiState.Running(SpeedPhase.PING), v.ui.value.speed)
        settle()
        assertEquals(
            listOf(SpeedUiState.Running(SpeedPhase.PING), SpeedUiState.Running(SpeedPhase.DOWNLOAD), SpeedUiState.Running(SpeedPhase.UPLOAD)),
            seen,
        )
        assertEquals(SpeedUiState.Done(result), v.ui.value.speed)
    }

    @Test fun doubleTapRunsTheTestOnce() = runTest {
        var runs = 0
        val v = vm { runs++; delay(1_000); result }
        settle()
        v.startSpeedTest(); v.startSpeedTest()
        settle()
        assertEquals(1, runs)
    }

    @Test fun failureShowsMessageAndAllowsRetry() = runTest {
        var fail = true
        val v = vm { if (fail) throw IOException("down") else result }
        settle()
        v.startSpeedTest(); settle()
        assertEquals(SpeedUiState.Failed(R.string.speed_failed), v.ui.value.speed)
        fail = false
        v.startSpeedTest(); settle()
        assertEquals(SpeedUiState.Done(result), v.ui.value.speed)
    }

    @Test fun cancelStopsTheTestAndGoesIdle() = runTest {
        var cancelled = false
        val v = vm {
            try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        }
        settle()
        v.startSpeedTest(); settle()
        assertTrue(v.ui.value.speed is SpeedUiState.Running)
        v.cancelSpeedTest(); settle()
        assertTrue(cancelled)
        assertEquals(SpeedUiState.Idle, v.ui.value.speed)
        // A cancelled test does not block the next one.
        v.startSpeedTest()
        assertTrue(v.ui.value.speed is SpeedUiState.Running)
        v.cancelSpeedTest(); settle()
    }

    @Test fun updateCheckStartsOnlyOnRequest() = runTest {
        var runs = 0
        val v = vm(update = { runs++; UpdateOutcome.UP_TO_DATE })
        settle()
        assertEquals(0, runs)
        assertEquals(UpdateUiState.Idle, v.ui.value.update)
    }

    @Test fun updateCheckShowsRunningThenTheMessageForEachOutcome() = runTest {
        val expected = mapOf(
            UpdateOutcome.UP_TO_DATE to R.string.update_check_up_to_date,
            UpdateOutcome.INSTALLING to R.string.update_check_installing,
            UpdateOutcome.REJECTED to R.string.update_check_rejected,
            UpdateOutcome.PERMISSION_NEEDED to R.string.update_check_permission,
            UpdateOutcome.NETWORK_ERROR to R.string.update_check_failed,
            UpdateOutcome.NO_RELEASE to R.string.update_check_failed, // a missing repo/release is not "up to date"
            UpdateOutcome.FAILED to R.string.update_check_failed,
        )
        for ((outcome, message) in expected) {
            val v = vm(update = { delay(10); outcome }); settle()
            v.checkForUpdates()
            assertEquals(UpdateUiState.Running, v.ui.value.update)
            settle()
            assertEquals(outcome.name, UpdateUiState.Done(message), v.ui.value.update)
        }
    }

    @Test fun anInstallThatEndsWithoutInstallingReplacesTheInstallingMessage() = runTest {
        val failed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val v = vm(update = { UpdateOutcome.INSTALLING }, installFailed = failed); settle()
        v.checkForUpdates(); settle()
        assertEquals(UpdateUiState.Done(R.string.update_check_installing), v.ui.value.update)
        failed.tryEmit(Unit); settle()
        assertEquals(UpdateUiState.Done(R.string.update_install_failed, failed = true), v.ui.value.update)
        v.checkForUpdates(); settle() // a retry starts clean
        assertEquals(UpdateUiState.Done(R.string.update_check_installing), v.ui.value.update)
    }

    @Test fun anInstallFailureThatOvertakesTheAnswerIsNotLost() = runTest {
        val failed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val v = vm(update = { failed.tryEmit(Unit); delay(10); UpdateOutcome.INSTALLING }, installFailed = failed); settle()
        v.checkForUpdates(); settle()
        assertEquals(UpdateUiState.Done(R.string.update_install_failed, failed = true), v.ui.value.update)
    }

    @Test fun anInstallFailureChangesNoOtherMessage() = runTest {
        val failed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val v = vm(installFailed = failed); settle()
        failed.tryEmit(Unit); settle()
        assertEquals(UpdateUiState.Idle, v.ui.value.update)
        v.checkForUpdates(); settle()
        failed.tryEmit(Unit); settle()
        assertEquals(UpdateUiState.Done(R.string.update_check_up_to_date), v.ui.value.update)
    }

    @Test fun updateCheckErrorShowsFailureAndAllowsRetry() = runTest {
        var fail = true
        val v = vm(update = { if (fail) throw IOException("x") else UpdateOutcome.UP_TO_DATE })
        settle()
        v.checkForUpdates(); settle()
        assertEquals(UpdateUiState.Done(R.string.update_check_failed), v.ui.value.update)
        fail = false
        v.checkForUpdates(); settle()
        assertEquals(UpdateUiState.Done(R.string.update_check_up_to_date), v.ui.value.update)
    }

    @Test fun doubleTapChecksOnce() = runTest {
        var runs = 0
        val v = vm(update = { runs++; delay(1_000); UpdateOutcome.UP_TO_DATE })
        settle()
        v.checkForUpdates(); v.checkForUpdates()
        settle()
        assertEquals(1, runs)
    }
}
