package io.github.yyusufak.yurtnet.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.yyusufak.yurtnet.R

/** Top-level destinations. */
enum class Route(@StringRes val title: Int) {
    HOME(R.string.nav_home),
    PROFILES(R.string.nav_profiles),
    ACTIVITY(R.string.nav_activity),
    SETTINGS(R.string.nav_settings),
    QUALITY(R.string.nav_quality),
    MENU(R.string.nav_menu),
}

/** Plain state-based navigation: one level deep, system back returns home. No extra dependency. */
@Composable
fun YurtNetNavHost(
    home: @Composable (onNavigate: (Route) -> Unit) -> Unit,
    profiles: @Composable (onBack: () -> Unit) -> Unit,
    activity: @Composable (onBack: () -> Unit) -> Unit,
    settings: @Composable (onBack: () -> Unit) -> Unit,
    quality: @Composable (onBack: () -> Unit) -> Unit,
    menu: @Composable (onBack: () -> Unit) -> Unit,
) {
    var route by rememberSaveable { mutableStateOf(Route.HOME) }
    BackHandler(enabled = route != Route.HOME) { route = Route.HOME }
    when (route) {
        Route.HOME -> home { route = it }
        Route.PROFILES -> profiles { route = Route.HOME }
        Route.ACTIVITY -> activity { route = Route.HOME }
        Route.SETTINGS -> settings { route = Route.HOME }
        Route.QUALITY -> quality { route = Route.HOME }
        Route.MENU -> menu { route = Route.HOME }
    }
}
