package io.github.yyusufak.yurtnet

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import io.github.yyusufak.yurtnet.net.NetworkBlocker
import io.github.yyusufak.yurtnet.net.networkBlockers
import androidx.compose.runtime.remember
import io.github.yyusufak.yurtnet.data.MealKind
import io.github.yyusufak.yurtnet.notify.MealReminders
import androidx.lifecycle.Lifecycle
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.yyusufak.yurtnet.speed.SpeedTest
import io.github.yyusufak.yurtnet.service.ReconnectService
import io.github.yyusufak.yurtnet.ui.YurtNetNavHost
import io.github.yyusufak.yurtnet.ui.activity.ActivityScreen
import io.github.yyusufak.yurtnet.ui.activity.ActivityViewModel
import io.github.yyusufak.yurtnet.ui.home.HomeEffect
import io.github.yyusufak.yurtnet.ui.home.HomeScreen
import io.github.yyusufak.yurtnet.ui.home.HomeViewModel
import io.github.yyusufak.yurtnet.ui.openUrl
import io.github.yyusufak.yurtnet.ui.settings.SettingsLinks
import io.github.yyusufak.yurtnet.ui.menu.MenuScreen
import io.github.yyusufak.yurtnet.ui.menu.MenuViewModel
import io.github.yyusufak.yurtnet.ui.profiles.ProfilesScreen
import io.github.yyusufak.yurtnet.ui.quality.QualityScreen
import io.github.yyusufak.yurtnet.ui.quality.QualityViewModel
import io.github.yyusufak.yurtnet.ui.quality.dayMedianLatencyMs
import io.github.yyusufak.yurtnet.ui.leave.LeaveScreen
import io.github.yyusufak.yurtnet.ui.leave.LeaveViewModel
import io.github.yyusufak.yurtnet.ui.leave.clearSignInBrowser
import io.github.yyusufak.yurtnet.ui.reset.ResetScreen
import io.github.yyusufak.yurtnet.ui.reset.ResetViewModel
import io.github.yyusufak.yurtnet.ui.profiles.ProfilesViewModel
import io.github.yyusufak.yurtnet.ui.settings.SettingsScreen
import io.github.yyusufak.yurtnet.ui.settings.SettingsViewModel
import io.github.yyusufak.yurtnet.ui.settings.UpdateUiState
import io.github.yyusufak.yurtnet.ui.tools.BackgroundScreen
import io.github.yyusufak.yurtnet.ui.tools.SpeedScreen
import io.github.yyusufak.yurtnet.ui.tools.ToolsScreen
import io.github.yyusufak.yurtnet.ui.theme.ThemeMode
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme
import io.github.yyusufak.yurtnet.update.UpdateNotification
import io.github.yyusufak.yurtnet.update.UpdateOutcome
import io.github.yyusufak.yurtnet.update.UpdateWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Kept lean for cold start: the first frame is drawn from the view model's cached state; the portal check,
 * the profile store (Keystore) and DataStore reads all run off the main thread inside the view model.
 */
class MainActivity : ComponentActivity() {
    private val container get() = (application as YurtNetApp).container

    private val home: HomeViewModel by viewModels {
        viewModelFactory {
            initializer {
                val c = container
                HomeViewModel(
                    portal = { withContext(Dispatchers.IO) { c.portal() } },
                    profiles = { c.profiles() },
                    cache = c.stateCache,
                    probe = { withContext(Dispatchers.IO) { c.probeAndRecord() } },
                    clock = System::currentTimeMillis,
                    gate = c.portalGate,
                    portalChanged = c.portalChanged,
                    onSessionChanged = { c.sessionChanged.tryEmit(Unit) },
                    onGsbConfirmed = { c.reconnectTrigger.onGsbSeen() },
                    onUserDisconnect = { c.reconnectTrigger.onUserDisconnect() },
                    onWrongCredentials = c::onWrongCredentials,
                    onLoginSucceeded = c::onLoginSucceeded,
                    onConnState = c::setConnState,
                    onLoginRefused = c::onLoginRefused,
                    wifiAssist = c.wifiAssist,
                    likelyOnGsb = { c.gsbDetector.lastKnownConnected() != null },
                    lockedIds = c.credentialLock.lockedIds,
                    disclaimerDismissed = c.appSettings.disclaimerDismissed,
                    onDisclaimerDismissed = c.appSettings::dismissDisclaimer,
                    starDue = c.starDue,
                    onStarAnswer = { starred ->
                        if (starred) c.appSettings.markStarDone() else c.appSettings.dismissStar(System.currentTimeMillis())
                    },
                    // Files only, on IO, and only after Home asked for it (see reloadMenuPreview): not part of the cold start.
                    menuPreview = { withContext(Dispatchers.IO) { c.todayHomeMenu() } },
                    menuRefresh = { c.refreshTodayMenu() },
                )
            }
        }
    }

    // Created on first use, i.e. when the profiles screen is first opened. The factory must not capture the
    // activity (the view model outlives it): only the application and the container.
    private val profiles: ProfilesViewModel by viewModels {
        viewModelFactory {
            initializer {
                val app = application as YurtNetApp
                val c = app.container
                ProfilesViewModel(
                    portal = { withContext(Dispatchers.IO) { c.portal() } },
                    store = { c.profiles() },
                    gate = c.portalGate,
                    onPortalChanged = { c.portalChanged.tryEmit(Unit) },
                    defaultAlias = { app.getString(R.string.profile_default_alias, it) },
                    onWrongCredentials = c::onWrongCredentials,
                    onLoginSucceeded = c::onLoginSucceeded,
                    onProfileRemoved = c::clearCredentialLock,
                    onPasswordEdited = c::clearCredentialLock,
                    lockedIds = c.credentialLock.lockedIds,
                    onLoginRefused = c::onLoginRefused,
                )
            }
        }
    }

    private val leave: LeaveViewModel by viewModels {
        viewModelFactory {
            initializer {
                val c = (application as YurtNetApp).container
                LeaveViewModel(
                    api = c.biz,
                    store = c.leaveStore,
                    today = { java.time.LocalDate.now() },
                    nowMs = System::currentTimeMillis,
                    clearBrowser = ::clearSignInBrowser,
                )
            }
        }
    }

    private val reset: ResetViewModel by viewModels {
        viewModelFactory {
            initializer {
                val c = (application as YurtNetApp).container
                ResetViewModel(
                    portal = { withContext(Dispatchers.IO) { c.portal() } },
                    store = { c.profiles() },
                    gate = c.portalGate,
                    onPasswordEdited = c::clearCredentialLock,
                )
            }
        }
    }

    // Created on first use, like the profiles one. Captures only the container, never the activity.
    private val activity: ActivityViewModel by viewModels {
        viewModelFactory {
            initializer {
                val c = (application as YurtNetApp).container
                ActivityViewModel(
                    portal = { withContext(Dispatchers.IO) { c.portal() } },
                    gate = c.portalGate,
                    portalChanged = merge(c.portalChanged, c.sessionChanged),
                    onOpenSession = { c.openSessionSince.value = it },
                )
            }
        }
    }

    // Created on first use. Only the container is captured; the speed test (and its HTTP client) is built when
    // the user starts it, bound to the Wi-Fi network.
    private val settings: SettingsViewModel by viewModels {
        viewModelFactory {
            initializer {
                val c = (application as YurtNetApp).container
                SettingsViewModel(
                    appSettings = c.appSettings,
                    themeSettings = c.themeSettings,
                    // Bound to the Wi-Fi network (like the portal): on mobile data it would spend ~25 MB of it and label
                    // mobile speed as the dorm's. Without a Wi-Fi network the test fails (the screen says so).
                    speedTest = { onPhase ->
                        val wifi = c.wifi.current() ?: throw java.io.IOException("not on Wi-Fi")
                        SpeedTest(c.wifi.httpFor(wifi)).run(onPhase)
                    },
                    checkUpdate = { onDownloading ->
                        UpdateWorker.runNow(applicationContext, onDownloading).also { outcome ->
                            // The button was pressed in the foreground: go straight to the permission screen.
                            c.updateAwaitsPermission = outcome == UpdateOutcome.PERMISSION_NEEDED
                            if (outcome == UpdateOutcome.PERMISSION_NEEDED) {
                                try {
                                    applicationContext.startActivity(UpdateNotification.unknownAppsSettings(applicationContext))
                                } catch (e: ActivityNotFoundException) {
                                    // The message still tells what to allow.
                                }
                            }
                        }
                    },
                    installFailed = c.installFailed,
                )
            }
        }
    }

    // Created on first use. Only the container is captured; the store reads its file lazily on IO.
    private val quality: QualityViewModel by viewModels {
        viewModelFactory {
            initializer {
                val c = (application as YurtNetApp).container
                QualityViewModel(
                    load = { c.qualityStore.buckets() },
                    clear = { c.qualityStore.clear() },
                )
            }
        }
    }

    // Created on first use. Only the container is captured; the files are read and the download made off the main thread.
    private val menu: MenuViewModel by viewModels {
        viewModelFactory {
            initializer {
                val c = (application as YurtNetApp).container
                MenuViewModel(
                    city = c.menuSettings.city,
                    saveCity = c.menuSettings::setCity,
                    local = { city, month -> c.menuRepository.local(city, month) },
                    refresh = { city, month -> c.menuRepository.refresh(city, month) },
                )
            }
        }
    }

    /** The answer does not matter: without the permission the service still runs, only its notification is hidden. */
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** The user just switched a notification on: ask for the permission if it is missing. */
    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /** Asks for POST_NOTIFICATIONS (API 33+) at the first Connect, once ever, so denial is not nagged. */
    private fun askNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < 33) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) return
        lifecycleScope.launch {
            val settings = container.appSettings
            if (settings.notificationPermissionAsked.first()) return@launch
            settings.markNotificationPermissionAsked()
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /** The system Wi-Fi screens are opened here (an Activity), never from the view model. */
    private fun handleHomeEffect(effect: HomeEffect) {
        when (effect) {
            HomeEffect.OpenWifiPanel -> openWifiScreen(Settings.Panel.ACTION_WIFI)
            HomeEffect.OpenWifiSettings -> openWifiScreen(Settings.ACTION_WIFI_SETTINGS)
        }
    }

    private fun openWifiScreen(action: String) {
        try {
            startActivity(Intent(action))
        } catch (e: ActivityNotFoundException) {
            // No panel on this ROM: the full settings page does the same job.
            try {
                if (action != Settings.ACTION_WIFI_SETTINGS) startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
            } catch (e2: ActivityNotFoundException) {
                // The hint on the home screen still tells what to do.
            }
        }
    }

    private var wifiCallback: ConnectivityManager.NetworkCallback? = null

    /**
     * While the screen is visible, Wi-Fi coming and going updates the status at once (seen live: after Wi-Fi was turned
     * off the screen kept saying "Giriş yapılmadı"). What changed while the app was away is reconciled once here
     * (the ON_START refresh skips a fresh cache); the callbacks for networks already there are then skipped.
     * Callbacks arrive on the main thread.
     */
    private fun watchWifi() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val known = container.wifi.all().toMutableSet()
        home.onWifiPresence(known.isNotEmpty())
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (known.add(network)) home.onWifiJoined()
            }

            override fun onLost(network: Network) {
                known.remove(network)
                if (known.isEmpty()) home.onWifiGone()
            }
        }
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        try {
            cm.registerNetworkCallback(request, callback, Handler(Looper.getMainLooper()))
            wifiCallback = callback
        } catch (e: RuntimeException) {
            // Too many callbacks or a ROM quirk: the status is still refreshed on every return to the app.
        }
    }

    private fun unwatchWifi() {
        val callback = wifiCallback ?: return
        wifiCallback = null
        try {
            getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(callback)
        } catch (e: IllegalArgumentException) {
            // Already unregistered.
        }
    }

    override fun onStart() {
        super.onStart()
        home.onHomeStarted(true)
        watchWifi()
        // Every time the app is opened, not only in a fresh process: the service ends when the Wi-Fi drops. With a fresh
        // cache nothing else calls onGsbConfirmed, so look here, off the main thread, whether we are on GSB Wi-Fi and
        // let the trigger start the service. This is a passive sighting: opening the app is not a reason to log back in
        // after Kes; only an explicit Bağlan / profile connect (onUserConnect) lifts the pause.
        lifecycleScope.launch(Dispatchers.IO) {
            if (!ReconnectService.isActive() && container.gsbDetector.gsbNetwork() != null) container.reconnectTrigger.onGsbSeen()
        }
    }

    override fun onResume() {
        super.onResume()
        // Back from "install unknown apps" with the permission given: go on with the update the user asked for.
        if (container.updateAwaitsPermission && packageManager.canRequestPackageInstalls()) {
            container.updateAwaitsPermission = false
            settings.checkForUpdates()
        }
    }

    /** The system's "update this app?" question, for an update started by a tap. */
    private fun openInstallConfirm(confirm: Intent) {
        container.installConfirm.value = null
        try {
            startActivity(confirm)
        } catch (e: ActivityNotFoundException) {
            // The notification opens the same question.
        } catch (e: SecurityException) {
            // Same.
        }
    }

    override fun onStop() {
        unwatchWifi()
        home.onHomeStarted(false)
        // Probes taken by the home screen alone (no service) must reach the disk; nothing pending is a no-op.
        container.flushQuality()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // The closed-app login's Wi-Fi watch follows both auto-login switches (and survives this activity).
        lifecycleScope.launch(Dispatchers.IO) {
            delay(1_000)
            container.startClosedAppAutoLoginSync()
        }
        // Meal reminder alarms: set (again) on every start; cheap, and it repairs whatever a ROM dropped.
        lifecycleScope.launch(Dispatchers.IO) {
            delay(2_000)
            MealReminders.sync(applicationContext, container)
        }
        // The daily update check follows the "Otomatik güncelle" switch. WorkManager starts here, off the main
        // thread and a little after the first frame, so the cold start does not pay for it.
        lifecycleScope.launch(Dispatchers.IO) {
            delay(3_000)
            container.loadAvailableUpdate()
            container.appSettings.autoUpdate.distinctUntilChanged().collect { UpdateWorker.sync(applicationContext, it) }
        }
        val vm = home
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { vm.effects.collect(::handleHomeEffect) }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { container.installConfirm.collect { if (it != null) openInstallConfirm(it) } }
        }
        val themeSettings = container.themeSettings
        setContent {
            val mode by themeSettings.mode.collectAsStateWithLifecycle(ThemeMode.SYSTEM)
            val dark = mode.isDark(isSystemInDarkTheme())
            val systemDark = isSystemInDarkTheme()
            DisposableEffect(dark, systemDark) {
                // Only when the app's own light/dark choice differs from the system's do the bar icons need overriding.
                if (dark != systemDark) {
                    val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                }
                onDispose { if (dark != systemDark) enableEdgeToEdge() }
            }
            YurtNetTheme(darkTheme = dark) {
                val state by vm.ui.collectAsStateWithLifecycle()
                LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.refresh() }
                YurtNetNavHost(
                    // Leaving Home (by any tab or link) ends a running "waiting for GSBWIFI"; rotation keeps it.
                    onNavigated = { vm.cancelWait() },
                    home = { navigate ->
                        // On entering Home (also coming back from another screen or the background) look today's dinner up again.
                        LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.reloadMenuPreview() }
                        val connectedSince by container.openSessionSince.collectAsStateWithLifecycle()
                        // A local file read, never the network; again when the connection state changes (new samples).
                        val latencyMs by produceState<Int?>(null, state.status) {
                            value = withContext(Dispatchers.IO) {
                                try {
                                    dayMedianLatencyMs(container.qualityStore.buckets(), System.currentTimeMillis())
                                } catch (e: Exception) {
                                    null
                                }
                            }
                        }
                        // Looked at again on every return to the app: the user may just have switched it off.
                        var resumed by remember { mutableIntStateOf(0) }
                        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed++ }
                        val blockers by produceState(emptySet<NetworkBlocker>(), state.status, resumed) {
                            value = withContext(Dispatchers.IO) {
                                networkBlockers(getSystemService(ConnectivityManager::class.java))
                            }
                        }
                        val newTag by container.availableUpdate.collectAsStateWithLifecycle()
                        // The settings view model runs the update; it is not created at cold start just for this card.
                        val update = if (newTag == null) UpdateUiState.Idle else settings.ui.collectAsStateWithLifecycle().value.update
                        HomeScreen(
                            newVersion = newTag?.removePrefix("v"),
                            update = update,
                            onUpdate = { settings.checkForUpdates() },
                            onDownloadUpdate = { openUrl(this@MainActivity, SettingsLinks.DOWNLOAD) },
                            blockers = blockers,
                            state = state,
                            onConnect = {
                                askNotificationPermissionOnce()
                                vm.connect()
                            },
                            onOpenWifiSettings = { openWifiScreen(Settings.ACTION_WIFI_SETTINGS) },
                            onDisconnect = vm::disconnect,
                            onSelectProfile = vm::selectProfile,
                            onNavigate = navigate,
                            onDismissDisclaimer = vm::dismissDisclaimer,
                            onStar = {
                                vm.answerStar(starred = true)
                                openUrl(this@MainActivity, SettingsLinks.GITHUB)
                            },
                            onStarLater = { vm.answerStar(starred = false) },
                            onEndOtherSession = vm::takeOver,
                            onRefresh = { vm.refresh(force = true) },
                            connectedSince = connectedSince,
                            latencyMs = latencyMs,
                        )
                    },
                    tools = { navigate -> ToolsScreen(onNavigate = navigate) },
                    profiles = { onBack ->
                        val profilesVm = profiles
                        val profilesState by profilesVm.ui.collectAsStateWithLifecycle()
                        ProfilesScreen(
                            state = profilesState,
                            onAdd = profilesVm::add,
                            onRemove = profilesVm::remove,
                            onSwitch = profilesVm::switchTo,
                            onBack = onBack,
                            onUpdate = profilesVm::update,
                            onEditDismissed = profilesVm::clearEditError,
                        )
                    },
                    activity = { onBack ->
                        val activityVm = activity
                        val activityState by activityVm.ui.collectAsStateWithLifecycle()
                        // Entering the screen loads (or skips when the data is fresh); rotation also lands here
                        // but the freshness check keeps it from refetching.
                        LaunchedEffect(Unit) { activityVm.onOpen() }
                        ActivityScreen(
                            state = activityState,
                            onRefresh = activityVm::refresh,
                            onShowEmptyChange = activityVm::setShowEmpty,
                            onLoadMore = activityVm::loadMore,
                            onBack = onBack,
                        )
                    },
                    settings = { navigate ->
                        val settingsVm = settings
                        val settingsState by settingsVm.ui.collectAsStateWithLifecycle()
                        val mealPrefs = container.mealPrefs
                        val dinner by remember { mealPrefs.reminder(MealKind.DINNER) }.collectAsStateWithLifecycle(null)
                        val breakfast by remember { mealPrefs.reminder(MealKind.BREAKFAST) }.collectAsStateWithLifecycle(null)
                        val reminders = buildMap {
                            dinner?.let { put(MealKind.DINNER, it) }
                            breakfast?.let { put(MealKind.BREAKFAST, it) }
                        }
                        SettingsScreen(
                            reminders = reminders,
                            onReminderEnabled = { kind, on ->
                                if (on) askNotificationPermission()
                                lifecycleScope.launch(Dispatchers.IO) {
                                    mealPrefs.setEnabled(kind, on)
                                    MealReminders.sync(applicationContext, container)
                                }
                            },
                            onReminderTime = { kind, time ->
                                lifecycleScope.launch(Dispatchers.IO) {
                                    mealPrefs.setTime(kind, time)
                                    MealReminders.sync(applicationContext, container)
                                }
                            },
                            state = settingsState,
                            onAutoReconnect = settingsVm::setAutoReconnect,
                            onAutoConnectWhenClosed = settingsVm::setAutoConnectWhenClosed,
                            onQuotaAlerts = settingsVm::setQuotaAlerts,
                            onQuotaAlertGb = settingsVm::setQuotaAlertGb,
                            onAutoUpdate = settingsVm::setAutoUpdate,
                            onCheckUpdate = settingsVm::checkForUpdates,
                            onTheme = settingsVm::setTheme,
                            onNavigate = navigate,
                        )
                    },
                    speed = { onBack ->
                        val settingsVm = settings
                        val settingsState by settingsVm.ui.collectAsStateWithLifecycle()
                        SpeedScreen(settingsState.speed, settingsVm::startSpeedTest, settingsVm::cancelSpeedTest, onBack)
                    },
                    background = { onBack -> BackgroundScreen(onBack) },
                    reset = { onBack ->
                        val resetVm = reset
                        val resetState by resetVm.ui.collectAsStateWithLifecycle()
                        LaunchedEffect(Unit) { resetVm.onOpen() }
                        ResetScreen(resetState, resetVm::setUsername, resetVm::submit, onBack)
                    },
                    leave = { onBack ->
                        val leaveVm = leave
                        val leaveState by leaveVm.ui.collectAsStateWithLifecycle()
                        LaunchedEffect(Unit) { leaveVm.onOpen() }
                        LeaveScreen(leaveState, leaveVm, onBack)
                    },
                    quality = { onBack ->
                        val qualityVm = quality
                        val qualityState by qualityVm.ui.collectAsStateWithLifecycle()
                        // Samples keep arriving while the app is in the background: read again on entering.
                        LaunchedEffect(Unit) { qualityVm.refresh() }
                        QualityScreen(state = qualityState, onClear = qualityVm::clearHistory, onBack = onBack)
                    },
                    menu = { onBack ->
                        val menuVm = menu
                        val menuState by menuVm.ui.collectAsStateWithLifecycle()
                        // On entering and on every return from the background: "today" may have moved on (midnight),
                        // and a refresh that failed earlier (offline, not logged in to GSBWIFI yet) is tried again.
                        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { menuVm.onOpen() }
                        val favorites by remember { container.mealPrefs.favorites }.collectAsStateWithLifecycle(emptySet())
                        MenuScreen(
                            favorites = favorites,
                            onToggleFavorite = { dish -> lifecycleScope.launch(Dispatchers.IO) { container.mealPrefs.toggleFavorite(dish) } },
                            state = menuState,
                            onPickDay = menuVm::pickDay,
                            onNextDay = menuVm::nextDay,
                            onPreviousDay = menuVm::previousDay,
                            onToday = menuVm::goToday,
                            onChooseCity = menuVm::chooseCity,
                            onChangeCity = menuVm::changeCity,
                            onCancelChangeCity = menuVm::cancelChangeCity,
                            onDismissMessage = menuVm::dismissMessage,
                        )
                    },
                )
            }
        }
    }
}
