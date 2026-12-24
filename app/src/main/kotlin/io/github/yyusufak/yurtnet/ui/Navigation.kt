package io.github.yyusufak.yurtnet.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme

/**
 * Destinations. The four tabs sit behind the bottom bar; the rest open over the current tab (no bar, a back arrow)
 * and go back to that tab.
 */
enum class Route(@StringRes val title: Int, val icon: ImageVector? = null) {
    HOME(R.string.nav_home, YurtIcons.Home),
    MENU(R.string.nav_menu, YurtIcons.Restaurant),
    TOOLS(R.string.nav_tools, YurtIcons.Tools),
    SETTINGS(R.string.nav_settings, YurtIcons.Settings),
    PROFILES(R.string.nav_profiles),
    ACTIVITY(R.string.nav_activity),
    QUALITY(R.string.nav_quality),
    SPEED(R.string.speed_title),

    BG(R.string.nav_bg),
    RESET(R.string.link_forgot_password),
    LEAVE(R.string.leave_title),
    ;

    val isTab: Boolean get() = icon != null
}

private val Tabs = Route.entries.filter { it.isTab }

/**
 * Plain state-based navigation, no extra dependency: the selected tab plus at most one screen opened over it.
 * System back closes the open screen, then returns from any other tab to Home.
 * [onNavigated] is told about every navigation the user makes (Home uses it to end a running wait for GSBWIFI).
 */
@Composable
fun YurtNetNavHost(
    home: @Composable (onNavigate: (Route) -> Unit) -> Unit,
    menu: @Composable (onBack: () -> Unit) -> Unit,
    tools: @Composable (onNavigate: (Route) -> Unit) -> Unit,
    settings: @Composable (onNavigate: (Route) -> Unit) -> Unit,
    profiles: @Composable (onBack: () -> Unit) -> Unit,
    activity: @Composable (onBack: () -> Unit) -> Unit,
    quality: @Composable (onBack: () -> Unit) -> Unit,
    speed: @Composable (onBack: () -> Unit) -> Unit,

    background: @Composable (onBack: () -> Unit) -> Unit,
    reset: @Composable (onBack: () -> Unit) -> Unit = {},
    leave: @Composable (onBack: () -> Unit) -> Unit = {},
    onNavigated: (Route) -> Unit = {},
) {
    var tab by rememberSaveable { mutableStateOf(Route.HOME) }
    var sub by rememberSaveable { mutableStateOf<Route?>(null) }
    BackHandler(enabled = sub != null || tab != Route.HOME) {
        if (sub != null) sub = null else tab = Route.HOME
    }
    val navigate: (Route) -> Unit = { route ->
        onNavigated(route)
        if (route.isTab) {
            tab = route
            sub = null
        } else {
            sub = route
        }
    }
    val closeSub = { sub = null }
    val goHome = { navigate(Route.HOME) }

    when (sub) {
        Route.PROFILES -> profiles(closeSub)
        Route.ACTIVITY -> activity(closeSub)
        Route.QUALITY -> quality(closeSub)
        Route.SPEED -> speed(closeSub)

        Route.BG -> background(closeSub)
        Route.RESET -> reset(closeSub)
        Route.LEAVE -> leave(closeSub)
        else -> Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            // The bar below takes the navigation-bar inset; the screen must not pad for it a second time.
            Box(Modifier.weight(1f).fillMaxWidth().consumeWindowInsets(WindowInsets.navigationBars)) {
                when (tab) {
                    Route.MENU -> menu(goHome)
                    Route.TOOLS -> tools(navigate)
                    Route.SETTINGS -> settings(navigate)
                    else -> home(navigate)
                }
            }
            BottomBar(selected = tab, onSelect = navigate)
        }
    }
}

@Composable
private fun BottomBar(selected: Route, onSelect: (Route) -> Unit) {
    val colors = YurtNetTheme.colors
    val description = stringResource(R.string.nav_bar_description)
    Column(Modifier.semantics { contentDescription = description }) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))
        NavigationBar(containerColor = colors.nav, tonalElevation = 0.dp) {
            for (route in Tabs) {
                val on = route == selected
                val label = stringResource(route.title)
                NavigationBarItem(
                    selected = on,
                    onClick = { onSelect(route) },
                    icon = { Icon(route.icon!!, contentDescription = null) },
                    label = { Text(label, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold) },
                    alwaysShowLabel = true,
                    colors = NavigationBarItemDefaults.colors(
                        indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                        selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                        unselectedIconColor = colors.text2,
                        unselectedTextColor = colors.text2,
                    ),
                )
            }
        }
    }
}
