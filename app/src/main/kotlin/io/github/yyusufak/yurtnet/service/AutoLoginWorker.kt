package io.github.yyusufak.yurtnet.service

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.yyusufak.yurtnet.AppContainer
import io.github.yyusufak.yurtnet.YurtNetApp
import io.github.yyusufak.yurtnet.data.AppSettings
import io.github.yyusufak.yurtnet.net.ConnState
import io.github.yyusufak.yurtnet.widget.WidgetStatus
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Logs in to the GSB portal while the app is closed. Started by [NetworkEventReceiver] (a Wi-Fi event, see
 * [WifiWatch]) and [BootReceiver] as expedited work, and every 15 minutes as periodic work when the system does
 * not let a background start the reconnect service (the fallback, see [scheduleFallback]).
 *
 * Everything is decided in [AutoLoginRunner]; the login is the very same [ReconnectLogin] the service uses.
 * No network constraint on purpose: a captive-portal Wi-Fi is not "validated", so a CONNECTED constraint would
 * hold the work back exactly when it is needed. The worker checks for the GSB network itself.
 */
class AutoLoginWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as YurtNetApp).container
        return try {
            run(container)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.success() // fail closed: an unreadable store never leads to a login; the next event or tick retries
        }
    }

    private suspend fun run(container: AppContainer): Result {
        if (inputData.getBoolean(KEY_MANUAL, false)) return runManual(container)
        val settings = container.appSettings
        var serviceStarted = false
        val lock = container.credentialLock
        val runner = AutoLoginRunner(
            settingOn = { settings.closedAppAutoLogin.first() },
            // The stored pause (Kes in an earlier process) counts; a failing read counts as paused (no login on a doubt).
            isPaused = { container.reconnectTrigger.isPausedNow(unreadableMeansPaused = true) },
            serviceActive = ReconnectService::isActive,
            selectedProfile = container::selectedProfile,
            isLocked = lock::isAutoBlocked, // a refused login holds back every automatic path too
            isGsb = { withContext(Dispatchers.IO) { container.gsbDetector.gsbNetwork() != null } },
            probe = { withContext(Dispatchers.IO) { container.connectivityProbe.probe() } },
            tryLogin = { profile ->
                // The stale-marker check runs inside the portal gate (see ReconnectLogin).
                val login = container.reconnectLogin(
                    failClosedOnStale = {
                        failClosedOnPendingLogin(lock::pendingAutoLogin, lock::lock, lock::clearPendingAutoLogin)
                    },
                )
                loginPastOldSession { login.tryLogin(profile) }
            },
            startService = { ReconnectService.start(applicationContext) },
            onWrongPassword = { StatusNotification.showWrongPassword(applicationContext) },
            onLoginRefused = { StatusNotification.showLoginRejected(applicationContext) },
            onDeviceLimit = { StatusNotification.showDeviceLimit(applicationContext) },
            onLoggedIn = {
                StatusNotification.cancelDeviceLimit(applicationContext)
                container.setConnState(ConnState.CONNECTED)
                // Same as the service: the activity list and the home screen changed behind a possibly open app.
                container.sessionChanged.tryEmit(Unit)
                container.portalChanged.tryEmit(Unit)
            },
            onServiceStart = { started ->
                serviceStarted = started
                if (!started) scheduleFallback(applicationContext, settings)
            },
            loadAttempt = container.autoAttempts::get,
            saveAttempt = container.autoAttempts::set,
            wallClock = System::currentTimeMillis,
        )
        val outcome = try {
            runner.run()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            armWatch(applicationContext, settings) // this event is used up whatever happened
            throw e
        }
        if (outcome != AutoLoginOutcome.DISABLED) {
            val armed = armWatch(applicationContext, settings)
            // The fallback also stands in for a refused Wi-Fi watch: keep it then. Last: this may cancel our own work.
            if (armed && serviceStarted) dropFallback(applicationContext, settings)
        }
        return when (outcome) {
            AutoLoginOutcome.DONE -> Result.success()
            AutoLoginOutcome.RETRY -> if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.success()
            AutoLoginOutcome.DISABLED -> {
                disarmWatch(applicationContext, settings, force = true)
                Result.success()
            }
        }
    }

    /**
     * The widget's Bağlan: a connect the user asked for, so the auto-login setting, Kes and the back-off do not
     * apply (and a success lifts them, like the in-app Bağlan); the wrong-password lock still does. The widget
     * is redrawn at the end whatever happened (a lock or a refused password changes what it shows).
     */
    private suspend fun runManual(container: AppContainer): Result {
        val lock = container.credentialLock
        val runner = ManualConnectRunner(
            selectedProfile = container::selectedProfile,
            isLocked = lock::isLocked,
            isGsb = { withContext(Dispatchers.IO) { container.gsbDetector.gsbNetwork() != null } },
            login = { profile ->
                container.reconnectLogin(
                    // Kes must not block a login the user asked for; a success lifts it (onLoggedIn).
                    isPaused = { false },
                    automatic = false,
                    failClosedOnStale = {
                        failClosedOnPendingLogin(lock::pendingAutoLogin, lock::lock, lock::clearPendingAutoLogin)
                    },
                ).login(profile)
            },
            onLoggedIn = { profileId ->
                container.onLoginSucceeded(profileId)
                container.sessionChanged.tryEmit(Unit)
                container.portalChanged.tryEmit(Unit)
            },
            onWrongPassword = { StatusNotification.showWrongPassword(applicationContext) },
        )
        // "Bağlanıyor…" is always lifted again, with a short hint when nothing came of the tap.
        var status = WidgetStatus.FAILED
        try {
            val outcome = runner.run()
            // What the tap found out is the freshest truth about the connection (a stale "Bağlı" ends here).
            when (outcome) {
                ManualConnectOutcome.SUCCESS -> container.setConnState(ConnState.CONNECTED)
                ManualConnectOutcome.NOT_ON_GSB -> container.setConnState(ConnState.NOT_ON_GSB)
                ManualConnectOutcome.NO_PROFILE -> Unit
                else -> container.setConnState(ConnState.LOGIN_REQUIRED)
            }
            status = when (outcome) {
                ManualConnectOutcome.SUCCESS, ManualConnectOutcome.WRONG_PASSWORD, ManualConnectOutcome.LOCKED -> WidgetStatus.IDLE
                ManualConnectOutcome.NOT_ON_GSB -> WidgetStatus.NOT_ON_GSB
                ManualConnectOutcome.DEVICE_LIMIT -> {
                    StatusNotification.showDeviceLimit(applicationContext)
                    WidgetStatus.DEVICE_LIMIT
                }
                ManualConnectOutcome.NO_PROFILE, ManualConnectOutcome.FAILED -> WidgetStatus.FAILED
            }
        } catch (e: CancellationException) {
            status = WidgetStatus.IDLE
            throw e
        } finally {
            container.setWidgetStatus(status, clearAfterMs = if (status == WidgetStatus.IDLE) null else HINT_MS)
        }
        return Result.success()
    }

    /** Only used for expedited work on Android 8-11, where it runs as a foreground service. */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notification = StatusNotification.autoLogin(applicationContext)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(StatusNotification.AUTO_LOGIN_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(StatusNotification.AUTO_LOGIN_ID, notification)
        }
    }

    companion object {
        private const val KEY_MANUAL = "manual"
        private const val MANUAL_NAME = "manual-connect"
        private const val HINT_MS = 10_000L
        private const val EVENT_NAME = "auto-login-event"
        private const val BOOT_NAME = "auto-login-boot"
        private const val PERIODIC_NAME = "auto-login-periodic"
        private const val RECHECK_NAME = "auto-login-recheck"
        private const val RECHECK_MINUTES = 30L
        private const val MAX_RETRIES = 3

        /**
         * One expedited run (unique, KEEP: events that arrive while one is queued or running are not piled up).
         * [boot] (also app update) uses a name of its own so that it is never dropped in favour of an
         * ordinary event run. Over the expedited quota it still runs, just not immediately.
         */
        fun enqueue(context: Context, boot: Boolean = false) {
            val request = OneTimeWorkRequestBuilder<AutoLoginWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(if (boot) BOOT_NAME else EVENT_NAME, ExistingWorkPolicy.KEEP, request)
        }

        /**
         * The widget's Bağlan: one expedited manual connect (see [runManual]). Unique and KEEP, so taps while one
         * is queued or running are not piled up.
         */
        fun enqueueManual(context: Context) {
            val request = OneTimeWorkRequestBuilder<AutoLoginWorker>()
                .setInputData(workDataOf(KEY_MANUAL to true))
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(MANUAL_NAME, ExistingWorkPolicy.KEEP, request)
        }

        /**
         * Arms the one-shot [WifiWatch] and keeps the slow periodic check that covers what it cannot see (and a
         * process the ROM killed). False when the system refuses the watch; the 15-minute fallback is then on.
         */
        suspend fun armWatch(context: Context, settings: AppSettings): Boolean {
            val recheck = PeriodicWorkRequestBuilder<AutoLoginWorker>(RECHECK_MINUTES, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(RECHECK_NAME, ExistingPeriodicWorkPolicy.KEEP, recheck)
            val armed = WifiWatch.arm(context)
            if (!armed) scheduleFallback(context, settings)
            return armed
        }

        /** The closed-app login is off: nothing may wake the app for it. [force]: see [dropFallback]. */
        suspend fun disarmWatch(context: Context, settings: AppSettings, force: Boolean = false) {
            WifiWatch.unregister(context)
            dropFallback(context, settings, force)
            WorkManager.getInstance(context).cancelUniqueWork(RECHECK_NAME)
        }

        /**
         * The system refused to start the service from the background: check every 15 minutes (the shortest
         * period WorkManager allows) and let the settings screen say so. Idempotent. The flag is written after
         * the work is queued; a flag without work is harmless, work without a flag cancels itself when the
         * setting is off.
         */
        suspend fun scheduleFallback(context: Context, settings: AppSettings) {
            val request = PeriodicWorkRequestBuilder<AutoLoginWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(PERIODIC_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
            if (!settings.backgroundRestricted.first()) settings.setBackgroundRestricted(true)
        }

        /**
         * Removes the fallback and its flag: the setting went off, or a start of the service worked after all.
         * Touches WorkManager only when the flag says the fallback exists (or [force], from the worker itself),
         * so a cold start does not pay for it. The flag goes first: this may run inside the periodic work itself,
         * and cancelling it cancels the caller at its next suspension point.
         */
        suspend fun dropFallback(context: Context, settings: AppSettings, force: Boolean = false) {
            val scheduled = settings.backgroundRestricted.first()
            if (!scheduled && !force) return
            if (scheduled) settings.setBackgroundRestricted(false)
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_NAME)
        }
    }
}
