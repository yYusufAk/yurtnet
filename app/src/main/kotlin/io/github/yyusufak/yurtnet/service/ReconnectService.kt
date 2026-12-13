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
import io.github.yyusufak.yurtnet.core.ReconnectPolicy
import io.github.yyusufak.yurtnet.data.Profile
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
 * Runs only while the app saw the GSB network (see [ReconnectTrigger]) and the setting is on. It ends itself
 * when the policy says stop (left GSB, wrong password), when the GSB Wi-Fi is lost, when the setting is turned
 * off or when the user disconnects on purpose. Not sticky: a killed process is not resurrected behind the
 * user's back (that would also forget a deliberate disconnect).
 */
class ReconnectService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var lostCallback: ConnectivityManager.NetworkCallback? = null
    private var destroyed = false

    @Volatile
    private var shownStatus: ServiceStatus = ServiceStatus.Checking

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Must come first: the system gave us a few seconds after startForegroundService.
        if (!enterForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (job?.isActive != true) job = scope.launch { run() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        synchronized(this) {
            destroyed = true
            lostCallback?.let { cb ->
                try {
                    getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(cb)
                } catch (e: IllegalArgumentException) {
                    // Already unregistered.
                }
            }
            lostCallback = null
        }
        scope.cancel()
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
        val container = (application as YurtNetApp).container
        if (container.reconnectTrigger.userPaused || !container.appSettings.autoReconnect.first()) {
            stopSelf()
            return
        }
        val gsb = withContext(Dispatchers.IO) { container.gsbDetector.gsbNetwork() }
        if (gsb == null) {
            stopSelf()
            return
        }
        watchForLoss(gsb)
        scope.launch {
            container.appSettings.autoReconnect.first { !it }
            stopSelf()
        }

        val loop = buildLoop(container)
        while (true) {
            when (val result = loop.step()) {
                StepResult.Continue -> delay(INTERVAL_MS)
                is StepResult.Stop -> {
                    if (result.reason == LoopStop.WRONG_CREDENTIALS) StatusNotification.showWrongPassword(this)
                    stopSelf()
                    return
                }
            }
        }
    }

    private fun buildLoop(container: AppContainer): ReconnectLoop {
        val login = ReconnectLogin(
            gate = container.portalGate,
            portal = container.portal,
            selectedProfile = { selectedProfile(container) },
            isLocked = { container.credentialLock.isLocked(it) },
            isPaused = { container.reconnectTrigger.userPaused },
            saveState = { container.stateCache.save(it, System.currentTimeMillis()) },
        )
        return ReconnectLoop(
            policy = ReconnectPolicy(),
            probe = { withContext(Dispatchers.IO) { container.connectivityProbe.probe() } },
            profile = { selectedProfile(container) },
            isLocked = { container.credentialLock.isLocked(it) },
            lock = { container.credentialLock.lock(it) },
            login = login::login,
            onLoggedIn = {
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

    private suspend fun selectedProfile(container: AppContainer): Profile? {
        val source = container.profiles()
        val id = source.selectedId.value
        return source.profiles.value.firstOrNull { it.id == id }
    }

    private fun show(status: ServiceStatus) {
        if (status == shownStatus) return
        shownStatus = status
        StatusNotification.updateStatus(this, status)
    }

    /** Stops the service when the GSB Wi-Fi itself disappears (leaving the dorm, Wi-Fi switched off). */
    private fun watchForLoss(gsb: Network) {
        val cm = getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) {
                if (network == gsb) stopSelf()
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

        /**
         * Starts the service. Returns false instead of throwing when the system refuses, e.g. a start from the
         * background on API 31+ (ForegroundServiceStartNotAllowedException is an IllegalStateException).
         */
        fun start(context: Context): Boolean = try {
            ContextCompat.startForegroundService(context, Intent(context, ReconnectService::class.java))
            true
        } catch (e: IllegalStateException) {
            false
        } catch (e: SecurityException) {
            false
        }

        fun stop(context: Context) {
            val intent = Intent(context, ReconnectService::class.java)
            context.stopService(intent)
        }
    }
}
