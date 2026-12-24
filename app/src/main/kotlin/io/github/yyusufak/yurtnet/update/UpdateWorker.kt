package io.github.yyusufak.yurtnet.update

import android.content.Context
import android.content.pm.PackageInstaller
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.yyusufak.yurtnet.BuildConfig
import io.github.yyusufak.yurtnet.YurtNetApp
import io.github.yyusufak.yurtnet.core.PortalClient
import io.github.yyusufak.yurtnet.ui.settings.AutostartGuide
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Once a day (and on the Settings button) looks for a newer release and installs it. Runs only when the
 * "Otomatik güncelle" switch is on, except for the button. It talks to GitHub through the phone's normal network
 * and never to the GSB portal: when GSB Wi-Fi is not logged in, the request just fails and the work is retried
 * later with backoff (never a login).
 */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        val container = (applicationContext as YurtNetApp).container
        if (!manual && !container.appSettings.autoUpdate.first()) return Result.success()

        val memory = PrefsUpdateMemory.of(applicationContext)
        val mode = InstallMode.of(
            manual = manual,
            xiaomi = AutostartGuide.appliesTo(Build.MANUFACTURER, Build.BRAND),
            silentRefused = memory.silentRefused(),
        )
        val runner = UpdateRunner(
            source = UpdateChecker(PortalClient.defaultHttp(), webBase = UpdateChecker.WEB_BASE),
            localVersion = BuildConfig.VERSION_NAME,
            dir = File(applicationContext.cacheDir, CACHE_DIR),
            manual = manual,
            failedTag = { memory.failed()?.tag },
            rememberFailure = { memory.recordFailure(FailedUpdate(it, PackageInstaller.STATUS_FAILURE_INVALID)) },
            install = UpdateInstaller(applicationContext, mode, memory)::install,
        )
        runner.onDownloading = { setProgress(workDataOf(KEY_DOWNLOADING to true)) }
        runner.onAvailable = { tag ->
            memory.setAvailable(tag)
            container.availableUpdate.value = tag
        }
        val outcome = runner.run()
        // The button sends the user to the settings screen itself; the daily run can only leave a notification.
        if (outcome == UpdateOutcome.PERMISSION_NEEDED && !manual) UpdateNotification.showNeedsPermission(applicationContext)
        val data = workDataOf(KEY_OUTCOME to outcome.name)
        return when {
            outcome != UpdateOutcome.NETWORK_ERROR -> Result.success(data)
            // The button waits for an answer: a retry would leave it hanging.
            manual -> Result.failure(data)
            runAttemptCount >= MAX_ATTEMPTS -> Result.success(data) // tomorrow's run tries again
            else -> Result.retry()
        }
    }

    /** Only used for expedited work on Android 8-11, where it runs as a foreground service. */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notification = UpdateNotification.checking(applicationContext)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(UpdateNotification.CHECKING_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(UpdateNotification.CHECKING_ID, notification)
        }
    }

    companion object {
        const val CACHE_DIR = "update"
        const val KEY_MANUAL = "manual"
        const val KEY_OUTCOME = "outcome"
        const val KEY_DOWNLOADING = "downloading"
        private const val DAILY_NAME = "update-daily"
        private const val NOW_NAME = "update-now"
        private const val MAX_ATTEMPTS = 5
        /** How long the button waits for "is there a new version?". */
        private val CHECK_TIMEOUT_MS = TimeUnit.SECONDS.toMillis(90)

        /** How long it then waits for the APK on a slow network. The work itself is not cancelled after this. */
        private val DOWNLOAD_TIMEOUT_MS = TimeUnit.MINUTES.toMillis(10)

        // CONNECTED: the phone has a working internet connection. A GSB Wi-Fi without login is not one.
        private val connected = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** Keeps the daily check scheduled while the setting is on, and removes it when it is off. Idempotent. */
        fun sync(context: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!enabled) {
                wm.cancelUniqueWork(DAILY_NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<UpdateWorker>(1, TimeUnit.DAYS)
                .setConstraints(connected)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                .build()
            wm.enqueueUniquePeriodicWork(DAILY_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        /**
         * The Settings button: one expedited run, ignoring the switch; waits for the outcome. Only the check itself has
         * a short limit: once a newer version was found ([onDownloading]), a slow download gets the long one.
         */
        suspend fun runNow(context: Context, onDownloading: () -> Unit = {}): UpdateOutcome {
            val wm = WorkManager.getInstance(context)
            val request = OneTimeWorkRequestBuilder<UpdateWorker>()
                .setConstraints(connected)
                .setInputData(workDataOf(KEY_MANUAL to true))
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            wm.enqueueUniqueWork(NOW_NAME, ExistingWorkPolicy.REPLACE, request)
            val answered = withTimeoutOrNull(CHECK_TIMEOUT_MS) {
                wm.getWorkInfoByIdFlow(request.id).first {
                    it != null && (it.state.isFinished || it.progress.getBoolean(KEY_DOWNLOADING, false))
                }
            }
            if (answered == null) {
                wm.cancelWorkById(request.id) // still waiting for a network
                return UpdateOutcome.NETWORK_ERROR
            }
            val info = if (answered.state.isFinished) {
                answered
            } else {
                onDownloading()
                withTimeoutOrNull(DOWNLOAD_TIMEOUT_MS) {
                    wm.getWorkInfoByIdFlow(request.id).first { it != null && it.state.isFinished }
                } ?: return UpdateOutcome.NETWORK_ERROR
            }
            return when (info.state) {
                WorkInfo.State.SUCCEEDED, WorkInfo.State.FAILED -> UpdateOutcome.parse(info.outputData.getString(KEY_OUTCOME))
                else -> UpdateOutcome.FAILED
            }
        }
    }
}
