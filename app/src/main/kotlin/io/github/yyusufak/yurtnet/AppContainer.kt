package io.github.yyusufak.yurtnet

import android.content.Context
import android.net.ConnectivityManager
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import io.github.yyusufak.yurtnet.core.BizClient
import io.github.yyusufak.yurtnet.core.PortalApi
import io.github.yyusufak.yurtnet.core.PortalClient
import io.github.yyusufak.yurtnet.core.Probe
import io.github.yyusufak.yurtnet.core.Sample
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.LogoutClock
import io.github.yyusufak.yurtnet.data.AppSettings
import io.github.yyusufak.yurtnet.data.AutoAttempts
import io.github.yyusufak.yurtnet.data.CredentialLock
import io.github.yyusufak.yurtnet.data.KeystoreCrypto
import io.github.yyusufak.yurtnet.data.LeaveStore
import io.github.yyusufak.yurtnet.data.MenuSettings
import io.github.yyusufak.yurtnet.data.MealPrefs
import io.github.yyusufak.yurtnet.core.Favorites
import io.github.yyusufak.yurtnet.core.homeMeal
import io.github.yyusufak.yurtnet.ui.home.HomeMenu
import io.github.yyusufak.yurtnet.ui.home.StarPrompt
import io.github.yyusufak.yurtnet.core.isNewer
import io.github.yyusufak.yurtnet.update.PrefsUpdateMemory
import io.github.yyusufak.yurtnet.update.UpdateChecker
import kotlinx.coroutines.flow.map
import java.time.LocalDateTime
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import io.github.yyusufak.yurtnet.menu.MenuRepository
import java.time.YearMonth
import java.time.ZoneId
import io.github.yyusufak.yurtnet.data.PrefsCookieStore
import io.github.yyusufak.yurtnet.data.Profile
import io.github.yyusufak.yurtnet.data.ProfileRepository
import io.github.yyusufak.yurtnet.data.QualityStore
import io.github.yyusufak.yurtnet.data.SentAlerts
import io.github.yyusufak.yurtnet.data.StateCache
import io.github.yyusufak.yurtnet.data.ThemeSettings
import io.github.yyusufak.yurtnet.net.CONNECTED_FRESH_MS
import io.github.yyusufak.yurtnet.net.ConnSnapshot
import io.github.yyusufak.yurtnet.net.ConnState
import io.github.yyusufak.yurtnet.net.ConnectivityProbe
import io.github.yyusufak.yurtnet.net.toConnState
import io.github.yyusufak.yurtnet.net.GsbDetector
import io.github.yyusufak.yurtnet.net.PortalGate
import io.github.yyusufak.yurtnet.net.WifiNetworks
import io.github.yyusufak.yurtnet.net.AndroidWifiAssist
import io.github.yyusufak.yurtnet.net.WifiAssist
import io.github.yyusufak.yurtnet.notify.QuotaNotifier
import io.github.yyusufak.yurtnet.service.AutoLoginWorker
import io.github.yyusufak.yurtnet.service.ProbeSample
import io.github.yyusufak.yurtnet.service.ReconnectLogin
import io.github.yyusufak.yurtnet.service.ReconnectService
import io.github.yyusufak.yurtnet.service.ReconnectTrigger
import io.github.yyusufak.yurtnet.service.wasSkipped
import io.github.yyusufak.yurtnet.service.StatusNotification
import io.github.yyusufak.yurtnet.service.WifiWatch
import io.github.yyusufak.yurtnet.widget.QuotaWidget
import io.github.yyusufak.yurtnet.widget.WidgetStatus
import androidx.glance.appwidget.updateAll
import java.io.File
import java.util.concurrent.TimeUnit
import java.io.IOException
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/** Hand-wired dependencies, one per process. Every member is lazy so nothing heavy happens at app start. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Every sequence of portal requests runs inside this, app-wide (home, profile switch, later the service). */
    val portalGate = PortalGate()

    /** Emitted when the portal session or the selected profile was changed behind the home screen's back. */
    val portalChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emitted by the home screen after a connect or disconnect: the portal's activity list has a new row. */
    val sessionChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    val cookies: PrefsCookieStore by lazy { PrefsCookieStore(appContext) }

    private val dataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            scope = scope,
            produceFile = { appContext.preferencesDataStoreFile("state") },
        )
    }
    val stateCache: StateCache by lazy { StateCache(dataStore) }
    val themeSettings: ThemeSettings by lazy { ThemeSettings(dataStore) }
    val appSettings: AppSettings by lazy { AppSettings(dataStore) }
    val menuSettings: MenuSettings by lazy { MenuSettings(dataStore) }
    val mealPrefs: MealPrefs by lazy { MealPrefs(dataStore) }

    /** GSB BİZ (dorm leave). A plain client: no portal cookies and no Wi-Fi binding. */
    val biz: BizClient by lazy {
        // Checking a sign-in has been seen to take GSB longer than the 15 seconds the portal gets.
        BizClient(PortalClient.defaultHttp().newBuilder().readTimeout(45, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS).build())
    }
    val leaveStore: LeaveStore by lazy {
        LeaveStore(File(appContext.filesDir, "biz_session.bin"), File(appContext.filesDir, "leave_profiles.bin"), KeystoreCrypto("yurtnet_leave"))
    }

    /** Month menus: files in `filesDir/menus`, the copy bundled in the APK, and the top-up from GitHub and the site. */
    val menuRepository: MenuRepository by lazy {
        MenuRepository(
            dir = File(appContext.filesDir, "menus"),
            bundled = { path ->
                try {
                    appContext.assets.open(path).bufferedReader().use { it.readText() }
                } catch (e: IOException) {
                    null // no such asset
                }
            },
            // A plain client: the menu is public data, so no portal cookies and no Wi-Fi binding.
            http = PortalClient.defaultHttp(),
            memory = menuSettings,
            now = { LocalDateTime.now(ZoneId.systemDefault()) },
            site = BuildConfig.MENU_SITE.takeIf { it.isNotEmpty() }?.toHttpUrlOrNull(),
        )
    }

    /** What the home card shows: today's breakfast until 12.30, today's dinner after. Files only (no network). */
    suspend fun todayHomeMenu(): HomeMenu {
        val city = menuSettings.city.first() ?: return HomeMenu()
        val now = LocalDateTime.now(ZoneId.systemDefault())
        val today = now.toLocalDate()
        val shown = homeMeal(menuRepository.local(city, YearMonth.from(today)), today, now.toLocalTime())
        val lines = shown.meal?.labels()?.take(2).orEmpty()
        val favorite = lines.isNotEmpty() && Favorites.inMeal(shown.meal, mealPrefs.favorites.first()).isNotEmpty()
        return HomeMenu(lines, shown.breakfast, favorite)
    }

    /** Tops this month's menu of the chosen province up (at most once per three hours); true when something new came. */
    suspend fun refreshTodayMenu(): Boolean {
        val city = menuSettings.city.first() ?: return false
        return menuRepository.refresh(city, YearMonth.now(ZoneId.systemDefault()))
    }

    /** When the last automatic login ran and how many failed in a row; shared by the service and the closed-app worker. */
    val autoAttempts: AutoAttempts by lazy { AutoAttempts(dataStore) }

    /** Profiles whose password the portal refused; the reconnect service never logs in with them. */
    val credentialLock: CredentialLock by lazy { CredentialLock(dataStore) }

    /** One entry per connectivity probe of the reconnect service; the quality history (Task 15) collects it. */
    val probeSamples = MutableSharedFlow<ProbeSample>(extraBufferCapacity = 64)

    /** Seven days of 5-minute buckets in `filesDir/quality.json`; the file is read on first use. */
    /** Login time of the open portal session as the Son hareketler screen last saw it; the home screen shows it when known. */
    val openSessionSince = kotlinx.coroutines.flow.MutableStateFlow<java.time.LocalDateTime?>(null)

    val qualityStore: QualityStore by lazy { QualityStore(File(appContext.filesDir, "quality.json")) }

    /** Shows the quota alerts (Task 16); fed by every save of the quota cache. */
    val quotaNotifier: QuotaNotifier by lazy {
        QuotaNotifier.create(appContext, appSettings, SentAlerts(dataStore))
    }

    /** Something the widget shows may have changed (see the triggers in `init`). */
    private val widgetDirty = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** What the last tap on the widget's Bağlan is doing or did (memory only: it is meaningless after a restart). */
    val widgetStatus = MutableStateFlow(WidgetStatus.IDLE)

    /** What is currently known about the connection (memory only); the widget's chip follows it. */
    val connState = MutableStateFlow(ConnSnapshot())

    private var connExpiry: Job? = null

    /**
     * Records what was just learned (and when); a change redraws the widget (the coalesced refresh). A "connected"
     * ages out after [CONNECTED_FRESH_MS] unless confirmed again, and the widget is redrawn then too.
     */
    @Synchronized
    fun setConnState(state: ConnState) {
        val old = connState.getAndUpdate { ConnSnapshot(state, System.currentTimeMillis()) }
        connExpiry?.cancel()
        connExpiry = if (state == ConnState.CONNECTED) {
            scope.launch {
                delay(CONNECTED_FRESH_MS + 1_000)
                refreshWidget()
            }
        } else {
            null
        }
        if (old.state != state) refreshWidget()
    }

    init {
        // Every freshly fetched quota (home screen, reconnect service, ...) ends in StateCache.save: this
        // one collector sees them all. The cached value read at start-up is not a save, so it never alerts.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            stateCache.saved.collect { saved ->
                try {
                    quotaNotifier.onQuota(saved)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // An alert that cannot be shown must never disturb fetching the quota.
                }
            }
        }
        // The home screen widget collects its data itself while it is live; these triggers only make sure a
        // widget whose session ended is drawn again. They all end in [refreshWidget], which coalesces them.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            stateCache.saved.collect { refreshWidget() }
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            stateCache.cleared.collect { refreshWidget() }
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            widgetDirty.collect {
                updateWidget()
                delay(WIDGET_COALESCE_MS) // changes meanwhile (save + lock + status in a burst) become one more redraw
            }
        }
        // App-wide, for as long as the process lives: every probe is recorded whoever made it. UNDISPATCHED
        // subscribes before the constructor returns, so no sample emitted right after can be missed.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            probeSamples.collect { s ->
                try {
                    qualityStore.record(Sample(s.atMs, s.latencyMs?.coerceIn(0L, Int.MAX_VALUE.toLong())?.toInt()))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A history that cannot be kept must never disturb the probing.
                }
            }
        }
    }

    /** Redraws every placed [QuotaWidget] from the cache; it can never disturb the caller. */
    private suspend fun updateWidget() {
        try {
            QuotaWidget().updateAll(appContext)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A widget that cannot be redrawn is not worth any failure elsewhere.
        }
    }

    /** The one way to ask for a redraw; bursts are coalesced and nothing here blocks the caller. */
    fun refreshWidget() {
        widgetDirty.tryEmit(Unit)
    }

    /** Sets the widget's connect [status]; a non-null [clearAfterMs] puts it back to idle unless it changed meanwhile. */
    fun setWidgetStatus(status: WidgetStatus, clearAfterMs: Long? = null) {
        widgetStatus.value = status
        refreshWidget()
        if (clearAfterMs == null) return
        scope.launch {
            delay(clearAfterMs)
            if (widgetStatus.compareAndSet(status, WidgetStatus.IDLE)) refreshWidget()
        }
    }

    /** Writes the waiting samples to disk (the service is stopping). */
    fun flushQuality() {
        scope.launch { qualityStore.flush() }
    }

    /**
     * The home screen's own probe: same check as the service's, recorded in the history too. Not being on a
     * Wi-Fi network at all says nothing about the Wi-Fi's quality, so that result is not recorded.
     */
    suspend fun probeAndRecord(): Probe {
        val started = SystemClock.elapsedRealtime()
        val result = try {
            connectivityProbe.probe()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            probeSamples.tryEmit(ProbeSample(System.currentTimeMillis(), null))
            throw e
        }
        if (result != Probe.NoWifi) {
            val latency = if (result == Probe.Online) SystemClock.elapsedRealtime() - started else null
            probeSamples.tryEmit(ProbeSample(System.currentTimeMillis(), latency))
        }
        return result
    }

    /** Starts and stops the reconnect service; remembers a deliberate disconnect. */
    val reconnectTrigger: ReconnectTrigger by lazy {
        ReconnectTrigger(
            autoReconnect = { appSettings.autoReconnect.first() },
            start = { ReconnectService.start(appContext) },
            stop = { ReconnectService.stop(appContext) },
            scope = scope,
            // Kes must also hold for the closed-app login, which runs in a process the trigger never sees.
            persistPause = appSettings::setUserPaused,
            persistedPause = { appSettings.userPaused.first() },
        )
    }

    /**
     * Keeps the Wi-Fi watch (closed-app login, [WifiWatch]) in step with "Düşünce otomatik bağlan" AND "Uygulama
     * kapalıyken de bağlan": registered while both are on, unregistered (and the 15-minute fallback dropped) as
     * soon as either goes off. Called at app start; the collector lives as long as the process, so a switch in
     * the settings screen is picked up here too.
     * Boot and app update are handled by BootReceiver.
     */
    fun startClosedAppAutoLoginSync() {
        if (!closedAppSyncStarted.compareAndSet(false, true)) return
        scope.launch {
            appSettings.closedAppAutoLogin.collect { enabled ->
                try {
                    if (enabled) {
                        AutoLoginWorker.armWatch(appContext, appSettings)
                    } else {
                        AutoLoginWorker.disarmWatch(appContext, appSettings)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The next change (or the worker, which checks the setting itself) repairs it.
                }
            }
        }
    }

    /**
     * The reconnect service is gone, and with it the only thing that watched the Wi-Fi: arm the one-shot watch again.
     * After [wifiLost] the network needs a moment to leave the system's list; a phone that is already back on a Wi-Fi
     * by then gets the event run at once, since no watch can be armed for a network that is there.
     */
    fun onReconnectServiceEnded(wifiLost: Boolean) {
        scope.launch {
            try {
                delay(SERVICE_END_SETTLE_MS)
                if (ReconnectService.isActive() || !appSettings.closedAppAutoLogin.first()) return@launch
                if (wifiLost && wifi.current() != null) AutoLoginWorker.enqueue(appContext)
                else AutoLoginWorker.armWatch(appContext, appSettings)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The periodic check arms it.
            }
        }
    }

    /** The release the last update check found (see [loadAvailableUpdate]); null when this version is the latest. */
    val availableUpdate = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /** The system's question about an update the user started; the activity opens it and clears this. */
    val installConfirm = kotlinx.coroutines.flow.MutableStateFlow<android.content.Intent?>(null)

    /** An install ended without installing: refused, cancelled or failed. */
    val installFailed = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** "Install unknown apps" was opened for an update: go on with it once the user allowed it. */
    @Volatile var updateAwaitsPermission = false

    /** Reads what an earlier process found. A small file; call it off the main thread. */
    fun loadAvailableUpdate() {
        val tag = PrefsUpdateMemory.of(appContext).available() ?: return
        if (isNewer(tag, UpdateChecker.runningVersion(BuildConfig.VERSION_NAME))) availableUpdate.compareAndSet(null, tag)
    }

    /** Time to ask for a GitHub star; the install date is the system's, so it survives updates. */
    val starDue: kotlinx.coroutines.flow.Flow<Boolean> by lazy {
        appSettings.starAsks.map {
            val installedAt = appContext.packageManager.getPackageInfo(appContext.packageName, 0).firstInstallTime
            StarPrompt.shouldShow(it, installedAt, System.currentTimeMillis())
        }
    }

    private val closedAppSyncStarted = java.util.concurrent.atomic.AtomicBoolean(false)

    /** The profile the user selected, or null (none yet / selection points nowhere). */
    suspend fun selectedProfile(): Profile? {
        val source = profiles()
        val id = source.selectedId.value
        return source.profiles.value.firstOrNull { it.id == id }
    }

    /**
     * The one checked login (portal gate, pause/profile/lock re-checks, pending marker, lock on a refused
     * password, quota save with the profile id) used by the reconnect service and the closed-app worker alike.
     */
    fun reconnectLogin(
        failClosedOnStale: suspend () -> Boolean = { false },
        /** Defaults to Kes; the widget's manual connect passes `{ false }` (the user asked for this login). */
        isPaused: () -> Boolean = { reconnectTrigger.userPaused },
        /** False for the widget's manual connect: a refused (not wrong-password) login holds back only the automatic paths. */
        automatic: Boolean = true,
    ): ReconnectLogin = ReconnectLogin(
        gate = portalGate,
        portal = portal,
        selectedProfile = ::selectedProfile,
        isLocked = { credentialLock.isLocked(it) },
        isRefused = { automatic && credentialLock.isRefused(it) },
        blockRefused = { onLoginRefused(it) },
        isPaused = isPaused,
        saveState = { state, profileId -> stateCache.save(state, System.currentTimeMillis(), profileId) },
        lock = {
            credentialLock.lock(it)
            refreshWidget() // the widget swaps its button for "Şifreyi güncelle"
        },
        markPending = { credentialLock.setPendingAutoLogin(it) },
        clearPending = { credentialLock.clearPendingAutoLogin() },
        failClosedOnStale = failClosedOnStale,
    )

    /**
     * Any login (service, widget, Connect, profile switch) was refused for a reason that is not a recognised wrong
     * password: the automatic paths stop for that profile until the user connects successfully (or edits it).
     */
    suspend fun onLoginRefused(profileId: String) {
        credentialLock.blockAuto(profileId)
        refreshWidget()
    }

    /** Any login (service, Connect, profile switch) was refused for a wrong password. */
    suspend fun onWrongCredentials(profileId: String) {
        credentialLock.lock(profileId)
        refreshWidget()
    }

    /**
     * A manual login worked: lift the profile's lock and its notification, and (re)start auto-reconnect, which
     * the user's own Connect also un-pauses (passive sightings never do).
     */
    suspend fun onLoginSucceeded(profileId: String) {
        credentialLock.clear(profileId)
        StatusNotification.cancelWrongPassword(appContext)
        StatusNotification.cancelDeviceLimit(appContext)
        setConnState(ConnState.CONNECTED)
        refreshWidget()
        autoAttempts.clear() // the user acted: earlier automatic failures no longer hold automatic attempts back
        reconnectTrigger.onUserConnect()
    }

    /** Remembers an automatic login's outcome for the next run's rate limit and back-off (even if cancelled meanwhile). */
    suspend fun recordAutoAttempt(result: LoginResult) {
        if (result.wasSkipped()) return // a pre-flight check said no: nothing was sent, nothing to back off from
        withContext(NonCancellable) {
            autoAttempts.set(autoAttempts.get().after(result, System.currentTimeMillis()))
        }
    }

    /** The profile was deleted, or (Task 12) its credentials were edited: its lock no longer applies. */
    suspend fun clearCredentialLock(profileId: String) {
        credentialLock.clear(profileId)
        StatusNotification.cancelWrongPassword(appContext)
        refreshWidget()
    }

    val wifi: WifiNetworks by lazy {
        WifiNetworks(appContext.getSystemService(ConnectivityManager::class.java))
    }
    val gsbDetector: GsbDetector by lazy { GsbDetector(wifi) }

    /** Wi-Fi switching/joining help for the home screen's Bağlan tap only; service, worker and widget never get it. */
    val wifiAssist: WifiAssist by lazy { AndroidWifiAssist(appContext) }
    val connectivityProbe: ConnectivityProbe by lazy { ConnectivityProbe(wifi, gsbDetector, cookies) { probe ->
        probe.toConnState()?.let(::setConnState)
        if (probe == Probe.Online) StatusNotification.cancelDeviceLimit(appContext) // online by other means: the notice is stale
    } }

    // ProfileRepository reads and decrypts its file in its constructor: build it on the IO dispatcher.
    private val profilesDeferred: Deferred<ProfileRepository> by lazy {
        scope.async {
            ProfileRepository(File(appContext.filesDir, "profiles.bin"), KeystoreCrypto())
        }
    }

    suspend fun profiles(): ProfileRepository = profilesDeferred.await()

    /** One for the whole app: Kes, a profile switch, the service and the widget all log in through [portal]. */
    private val logoutClock = LogoutClock()

    /** A portal client bound to the GSB Wi-Fi network, or null when no Wi-Fi network reaches the portal. */
    val portal: suspend () -> PortalApi? = {
        gsbDetector.gsbNetwork()?.let { network ->
            // Shares pool and dispatcher with the cached per-network client; a failed request drops the
            // remembered GSB network so the next call re-detects.
            val http = wifi.httpFor(network).newBuilder()
                .addInterceptor { chain ->
                    try {
                        chain.proceed(chain.request())
                    } catch (e: IOException) {
                        gsbDetector.invalidate(network)
                        throw e
                    }
                }
                .build()
            PortalClient(http, cookies, logoutClock = logoutClock)
        }
    }

    private companion object {
        const val WIDGET_COALESCE_MS = 500L
        const val SERVICE_END_SETTLE_MS = 1_500L
    }
}
