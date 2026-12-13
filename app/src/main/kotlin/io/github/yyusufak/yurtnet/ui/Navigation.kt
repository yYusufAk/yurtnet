package io.github.yyusufak.yurtnet.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.yyusufak.yurtnet.R

/** Top-level destinations. Later tasks replace the placeholder branch of [YurtNetNavHost] for their route. */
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
) {
    var route by rememberSaveable { mutableStateOf(Route.HOME) }
    BackHandler(enabled = route != Route.HOME) { route = Route.HOME }
    when (route) {
        Route.HOME -> home { route = it }
        Route.PROFILES -> profiles { route = Route.HOME }
        Route.ACTIVITY -> activity { route = Route.HOME }
        Route.SETTINGS -> settings { route = Route.HOME }
        Route.QUALITY -> quality { route = Route.HOME }
        else -> PlaceholderScreen(route.title) { route = Route.HOME }
    }
}

@Composable
private fun PlaceholderScreen(@StringRes title: Int, onBack: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.nav_back)) }
            Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.placeholder_soon), style = MaterialTheme.typography.bodyLarge)
        }
    }
}
