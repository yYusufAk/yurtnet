package io.github.yyusufak.yurtnet

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.yyusufak.yurtnet.ui.YurtNetNavHost
import io.github.yyusufak.yurtnet.ui.activity.ActivityScreen
import io.github.yyusufak.yurtnet.ui.activity.ActivityViewModel
import io.github.yyusufak.yurtnet.ui.home.HomeScreen
import io.github.yyusufak.yurtnet.ui.home.HomeViewModel
import io.github.yyusufak.yurtnet.ui.profiles.ProfilesScreen
import io.github.yyusufak.yurtnet.ui.profiles.ProfilesViewModel
import io.github.yyusufak.yurtnet.ui.theme.ThemeMode
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.merge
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
                    probe = { withContext(Dispatchers.IO) { c.connectivityProbe.probe() } },
                    clock = System::currentTimeMillis,
                    gate = c.portalGate,
                    portalChanged = c.portalChanged,
                    onSessionChanged = { c.sessionChanged.tryEmit(Unit) },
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
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val vm = home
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
                    home = { navigate ->
                        HomeScreen(
                            state = state,
                            onConnect = vm::connect,
                            onDisconnect = vm::disconnect,
                            onSelectProfile = vm::selectProfile,
                            onNavigate = navigate,
                        )
                    },
                    profiles = { onBack ->
                        val profilesVm = profiles
                        val profilesState by profilesVm.ui.collectAsStateWithLifecycle()
                        ProfilesScreen(
                            state = profilesState,
                            onAdd = profilesVm::add,
                            onRemove = profilesVm::remove,
                            onSwitch = profilesVm::switchTo,
                            onBack = onBack,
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
                            onBack = onBack,
                        )
                    },
                )
            }
        }
    }
}
