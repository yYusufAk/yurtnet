package io.github.yyusufak.yurtnet.ui.tools

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.ui.Route
import io.github.yyusufak.yurtnet.ui.YurtIcons
import io.github.yyusufak.yurtnet.ui.components.GroupCard
import io.github.yyusufak.yurtnet.ui.components.RowDivider
import io.github.yyusufak.yurtnet.ui.components.SectionLabel
import io.github.yyusufak.yurtnet.ui.components.TabScreen
import io.github.yyusufak.yurtnet.ui.openUrl
import io.github.yyusufak.yurtnet.ui.settings.SettingsLinks
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme

/** The "Araçlar" tab: the connection tools and the dorm-network shortcuts (the password pages open in the browser). */
@Composable
fun ToolsScreen(onNavigate: (Route) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    TabScreen(R.string.nav_tools, modifier) {
        SectionLabel(stringResource(R.string.tools_group_connection))
        GroupCard {
            ToolRow(YurtIcons.Speed, R.string.speed_title, R.string.tool_speed_caption, accent = true) { onNavigate(Route.SPEED) }
            RowDivider()
            ToolRow(YurtIcons.Quality, R.string.nav_quality, R.string.tool_quality_caption, accent = true) { onNavigate(Route.QUALITY) }
            RowDivider()
            ToolRow(YurtIcons.History, R.string.nav_activity, R.string.tool_activity_caption, accent = true) { onNavigate(Route.ACTIVITY) }
        }
        SectionLabel(stringResource(R.string.tools_group_dorm))
        GroupCard { ToolRow(YurtIcons.Suitcase, R.string.leave_title, R.string.tool_leave_caption, accent = true) { onNavigate(Route.LEAVE) } }
        SectionLabel(stringResource(R.string.tools_group_home))
        GroupCard { WidgetRow() }
        SectionLabel(stringResource(R.string.tools_group_network))
        GroupCard {
            ToolRow(YurtIcons.Key, R.string.link_forgot_password, R.string.tool_reset_caption) { onNavigate(Route.RESET) }
            RowDivider()
            ToolRow(YurtIcons.Lock, R.string.link_change_password, R.string.tool_link_caption) { openUrl(context, SettingsLinks.CHANGE_PASSWORD) }
        }
        Text(
            stringResource(R.string.links_hint),
            Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = YurtNetTheme.colors.text3,
        )
    }
}

/** One tool: icon tile, title, caption, chevron. [accent] tints the tile with the accent container. */
@Composable
internal fun ToolRow(
    icon: ImageVector,
    @StringRes title: Int,
    @StringRes caption: Int,
    accent: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = YurtNetTheme.colors
    Surface(onClick = onClick, color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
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
                Text(stringResource(caption), style = MaterialTheme.typography.bodySmall, color = colors.text2)
            }
            Icon(YurtIcons.ChevronRight, contentDescription = null, Modifier.size(20.dp), tint = colors.text3)
        }
    }
}
