package io.github.yyusufak.yurtnet.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.content.ContextCompat
import io.github.yyusufak.yurtnet.AppContainer
import io.github.yyusufak.yurtnet.YurtNetApp
import io.github.yyusufak.yurtnet.data.AutoAttempt
import io.github.yyusufak.yurtnet.net.ConnState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Keeps the GSBWIFI session alive: every [INTERVAL_MS] it probes the connection and, when the captive portal
 * has logged us out, logs in again with the selected profile (decisions in [ReconnectLoop]).
 *
 * Runs only while the GSB network was seen (by the app, see [ReconnectTrigger], or by the closed-app login, see
 * [AutoLoginWorker]), the setting is on and the user has not disconnected on purpose (the pause is persisted). It ends itself
 * when the policy says stop (left GSB, wrong password), when the GSB Wi-Fi is lost, when the setting is turned
 * off or when the user disconnects on purpose. Not sticky: a killed process is not resurrected behind the
 * user's back (that would also forget a deliberate disconnect).
 */
class ReconnectService : Service() {

    // Backstop: whatever escapes the loop's own handling ends the service instead of crashing the app.
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ -> finish() },
    )

    private val runner = SingleRun(scope)

    @Volatile
    private var lastStartId = 0

    private var settingJob: Job? = null

    /** Set once the service is on its way out: no notification may be (re)posted after that. */
    @Volatile
    private var stopping = false

    private var lostCallback: ConnectivityManager.NetworkCallback? = null
    private var destroyed = false

    /** The GSB Wi-Fi itself went away (not a stop by the user or a refused login). */
    @Volatile
    private var wifiLost = false

    @Volatile
    private var shownStatus: ServiceStatus = ServiceStatus.Checking

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        activity.markCreated()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        // Must come first, also for a stop request: every startForegroundService owes the system a startForeground.
        if (!enterForeground()) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP) {
            // False when a newer start is already queued behind this one: that one wins.
            if (stopSelfResult(startId)) stopping = true
            return START_NOT_STICKY
        }
        runner.startIfIdle { run() }
        return START_NOT_STICKY
    }

    /** Drops the Wi-Fi-loss callback and the setting watcher of the previous run. */
    private fun clearWatchers() {
        settingJob?.cancel()
        settingJob = null
        synchronized(this) {
            lostCallback?.let { cb ->
                try {
                    getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(cb)
                } catch (e: IllegalArgumentException) {
                    // Already unregistered.
                }
            }
            lostCallback = null
        }
    }

    /** Ends the service from inside; a start that arrived meanwhile keeps it alive with a fresh run. */
    private fun finish() {
        stopping = true
        if (!stopSelfResult(lastStartId)) {
            stopping = false
            // Never two loops, and the new run starts only after the old one is completely done (a login in
            // flight still holds its pending marker, which the new run must not mistake for a stale one).
            runner.replace { run() }
        }
    }

    override fun onDestroy() {
        stopping = true
        activity.markDestroyed()
        synchronized(this) { destroyed = true }
        clearWatchers()
        scope.cancel()
        val container = (application as YurtNetApp).container
        container.flushQuality()
        container.onReconnectServiceEnded(wifiLost)
        StatusNotification.cancelStatus(this)
        super.onDestroy()
    }

    /** False when the system refuses (e.g. ForegroundServiceStartNotAllowedException from the background). */
    private fun enterForeground(): Boolean = try {
        // A repeated start keeps showing whatever the running loop last reported.
        val n = StatusNotification.status(this, shownStatus)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(StatusNotification.STATUS_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(StatusNotification.STATUS_ID, n)
        }
        true
    } catch (e: IllegalStateException) {
        false // ForegroundServiceStartNotAllowedException (API 31+) is an IllegalStateException
    } catch (e: SecurityException) {
        false
    }

    private suspend fun run() {
        try {
            runLoop()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            finish() // fail closed: an unreadable store or Keystore never leads to a login
        } finally {
            // A run owns the watchers it registered: they go when it ends, before any successor starts
            // (SingleRun joins), so a cancelled run cannot leave or re-register one behind a newer run.
            clearWatchers()
        }
    }

    private suspend fun runLoop() {
        val container = (application as YurtNetApp).container
        if (container.reconnectTrigger.isPausedNow() || !container.appSettings.autoReconnect.first()) {
            finish()
            return
        }
        wifiLost = false
        val lock = container.credentialLock
        // A login request whose outcome was never recorded (process died): treat that profile as locked.
        // Inside the portal gate: the closed-app worker may be mid-login right now, and its live marker must
        // not be mistaken for a stale one (the marker is only ever set inside a gate hold).
        val stale = container.portalGate.withPortal {
            failClosedOnPendingLogin(lock::pendingAutoLogin, lock::lock, lock::clearPendingAutoLogin)
        }
        if (stale) {
            StatusNotification.showWrongPassword(this)
            finish()
            return
        }
        settingJob = scope.launch {
            container.appSettings.autoReconnect.first { !it }
            finish()
        }
        // A missed detection is transient while a Wi-Fi network is connected: keep waiting (30 s cadence) instead of
        // ending for good; only no Wi-Fi at all, Kes or a bounded run of misses ends the service here.
        val gsb = awaitGsbNetwork(
            detect = {
                withContext(Dispatchers.IO) { container.gsbDetector.gsbNetwork() ?: container.gsbDetector.lastKnownConnected() }
            },
            wifiConnected = { container.wifi.current() != null },
            isPaused = { container.reconnectTrigger.userPaused },
            intervalMs = INTERVAL_MS,
        )
        if (gsb == null) {
            finish()
            return
        }
        watchForLoss(gsb)

        // Rate limit and back-off continue from the last automatic attempt of any process (the closed-app worker).
        val loop = buildLoop(container, container.autoAttempts.get())
        while (true) {
            val result = loop.step()
            // Should the ROM kill this process, the next login page still wakes the app. Not while the page is up.
            if (!WifiWatch.portalArmed && container.appSettings.closedAppAutoLogin.first()) WifiWatch.arm(this)
            when (result) {
                StepResult.Continue -> delay(loop.nextDelayMs(INTERVAL_MS))
                is StepResult.Stop -> {
                    when (result.reason) {
                        LoopStop.WRONG_CREDENTIALS -> StatusNotification.showWrongPassword(this)
                        LoopStop.LOGIN_REFUSED -> StatusNotification.showLoginRejected(this)
                        else -> Unit
                    }
                    finish()
                    return
                }
            }
        }
    }

    private fun buildLoop(container: AppContainer, previous: AutoAttempt): ReconnectLoop {
        val login = container.reconnectLogin()
        val policy = previous.policy(SystemClock.elapsedRealtime(), System.currentTimeMillis())
        // Only the first login of this Wi-Fi join may meet the phone's own old session.
        var waits = OLD_SESSION_WAITS_MS
        return ReconnectLoop(
            policy = policy,
            probe = { withContext(Dispatchers.IO) { container.connectivityProbe.probe() } },
            profile = container::selectedProfile,
            isLocked = { container.credentialLock.isLocked(it) },
            lock = { container.credentialLock.lock(it) },
            isRefused = { container.credentialLock.isRefused(it) },
            blockAuto = { container.onLoginRefused(it) },
            login = { profile ->
                val result = checkNotNull(loginPastOldSession(waits) { login.login(profile) })
                waits = emptyList()
                result.also { container.recordAutoAttempt(it) }
            },
            onDeviceLimit = { StatusNotification.showDeviceLimit(this) },
            onLoggedIn = {
                StatusNotification.cancelDeviceLimit(this)
                container.setConnState(ConnState.CONNECTED)
                // The Activity list has a new row and the home screen's status/quota changed behind its back.
                container.sessionChanged.tryEmit(Unit)
                container.portalChanged.tryEmit(Unit)
            },
            isPaused = { container.reconnectTrigger.userPaused },
            clock = SystemClock::elapsedRealtime,
            wallClock = System::currentTimeMillis,
            onSample = { container.probeSamples.tryEmit(it) },
            onStatus = ::show,
        )
    }

    private fun show(status: ServiceStatus) {
        if (stopping || status == shownStatus) return
        shownStatus = status
        StatusNotification.updateStatus(this, status)
    }

    /** Stops the service when the GSB Wi-Fi itself disappears (leaving the dorm, Wi-Fi switched off). */
    private fun watchForLoss(gsb: Network) {
        val cm = getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) {
                if (network == gsb) {
                    wifiLost = true
                    finish()
                }
            }
        }
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        synchronized(this) {
            if (destroyed) return
            cm.registerNetworkCallback(request, callback)
            lostCallback = callback
        }
    }

    companion object {
        private const val INTERVAL_MS = 30_000L
        private val activity = ServiceActivity()
        private const val ACTION_STOP = "io.github.yyusufak.yurtnet.action.STOP_RECONNECT"

        /**
         * Starts the service. Returns false instead of throwing when the system refuses, e.g. a start from the
         * background on API 31+ (ForegroundServiceStartNotAllowedException is an IllegalStateException).
         */
        fun start(context: Context): Boolean = try {
            ContextCompat.startForegroundService(context, Intent(context, ReconnectService::class.java))
            activity.markStartRequested()
            true
        } catch (e: IllegalStateException) {
            false
        } catch (e: SecurityException) {
            false
        }

        /** The service runs or a start is on its way (process-wide); the closed-app worker then leaves everything to it. */
        fun isActive(): Boolean = activity.shouldSendStop()

        /**
         * Asks the service to end. Delivered as a start command (not stopService) so that a stop right after a
         * start cannot leave a startForegroundService unanswered; the service enters the foreground first.
         * Does nothing when the service is neither running nor about to start.
         */
        fun stop(context: Context) {
            if (!activity.shouldSendStop()) return // not running, nothing pending: do not start it just to stop it
            val intent = Intent(context, ReconnectService::class.java).setAction(ACTION_STOP)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: IllegalStateException) {
                // Not allowed to start from here: then no foreground-started instance can be waiting either.
            } catch (e: SecurityException) {
            }
        }
    }
}
