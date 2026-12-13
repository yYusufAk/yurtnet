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
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.yyusufak.yurtnet.ui.YurtNetNavHost
import io.github.yyusufak.yurtnet.ui.home.HomeScreen
import io.github.yyusufak.yurtnet.ui.home.HomeViewModel
import io.github.yyusufak.yurtnet.ui.theme.ThemeMode
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme
import kotlinx.coroutines.Dispatchers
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
                    clock = System::currentTimeMillis,
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val vm = home
        val themeSettings = container.themeSettings
        setContent {
            val mode by themeSettings.mode.collectAsStateWithLifecycle(ThemeMode.SYSTEM)
            val dark = mode.isDark(isSystemInDarkTheme())
            DisposableEffect(dark) {
                // The app's own light/dark choice may differ from the system's, so set bar icon colours here.
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            YurtNetTheme(darkTheme = dark) {
                val state by vm.ui.collectAsStateWithLifecycle()
                LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.refresh() }
                YurtNetNavHost { navigate ->
                    HomeScreen(
                        state = state,
                        onConnect = vm::connect,
                        onDisconnect = vm::disconnect,
                        onSelectProfile = vm::selectProfile,
                        onNavigate = navigate,
                    )
                }
            }
        }
    }
}
