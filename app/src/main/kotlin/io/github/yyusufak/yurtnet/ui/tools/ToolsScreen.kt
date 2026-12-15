package io.github.yyusufak.yurtnet.ui.tools

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.ui.Route
import io.github.yyusufak.yurtnet.ui.YurtIcons
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme

/** The "Araçlar" tab: shortcuts to the tools. The rows that are still inside Settings move here screen by screen. */
@Composable
fun ToolsScreen(onNavigate: (Route) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(R.string.nav_tools),
            Modifier.heightIn(min = 48.dp).padding(top = 8.dp),
            style = MaterialTheme.typography.headlineMedium,
        )
        ToolGroup {
            ToolRow(YurtIcons.Quality, R.string.nav_quality, accent = true) { onNavigate(Route.QUALITY) }
            ToolRow(YurtIcons.History, R.string.nav_activity, accent = true, divider = true) { onNavigate(Route.ACTIVITY) }
        }
    }
}

/** A rounded card holding [ToolRow]s separated by hairlines. */
@Composable
internal fun ToolGroup(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, YurtNetTheme.colors.line),
    ) {
        Column(Modifier.fillMaxWidth()) { content() }
    }
}

/** One tool: icon tile, title, optional caption, chevron. [accent] tints the tile with the accent container. */
@Composable
internal fun ToolRow(
    icon: ImageVector,
    @StringRes title: Int,
    modifier: Modifier = Modifier,
    @StringRes caption: Int? = null,
    accent: Boolean = false,
    divider: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = YurtNetTheme.colors
    Column {
        if (divider) HorizontalDivider(color = colors.line)
        Surface(onClick = onClick, color = MaterialTheme.colorScheme.surface, modifier = modifier.fillMaxWidth()) {
            Row(
                Modifier.heightIn(min = 68.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (accent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = if (accent) MaterialTheme.colorScheme.onPrimaryContainer else colors.text2,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(icon, contentDescription = null, Modifier.padding(10.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
                    if (caption != null) Text(stringResource(caption), style = MaterialTheme.typography.bodySmall, color = colors.text2)
                }
                Icon(YurtIcons.ChevronRight, contentDescription = null, Modifier.size(20.dp), tint = colors.text3)
            }
        }
    }
}
