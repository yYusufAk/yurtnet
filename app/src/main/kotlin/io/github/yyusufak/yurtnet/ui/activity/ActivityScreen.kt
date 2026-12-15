package io.github.yyusufak.yurtnet.ui.activity

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.ActivityRow
import io.github.yyusufak.yurtnet.core.formatDuration
import io.github.yyusufak.yurtnet.core.formatMegabytes
import io.github.yyusufak.yurtnet.ui.YurtIcons
import io.github.yyusufak.yurtnet.ui.components.GroupCard
import io.github.yyusufak.yurtnet.ui.components.PillButton
import io.github.yyusufak.yurtnet.ui.components.PillKind
import io.github.yyusufak.yurtnet.ui.components.RowDivider
import io.github.yyusufak.yurtnet.ui.components.SubScreen
import io.github.yyusufak.yurtnet.ui.components.YSwitch
import io.github.yyusufak.yurtnet.ui.currentLocale
import io.github.yyusufak.yurtnet.ui.durationUnits
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** "Son hareketler": the portal's last 10 sessions; the open one is marked, empty ones can be shown. */
@Composable
fun ActivityScreen(
    state: ActivityUiState,
    onRefresh: () -> Unit,
    onShowEmptyChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onLoadMore: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = YurtNetTheme.colors
    SubScreen(
        R.string.nav_activity,
        onBack,
        modifier,
        trailing = {
            if (state.loading) {
                val loadingDescription = stringResource(R.string.activity_loading)
                CircularProgressIndicator(
                    Modifier.size(20.dp).semantics { contentDescription = loadingDescription },
                    strokeWidth = 2.dp,
                )
            }
            val refresh = stringResource(R.string.activity_refresh)
            Surface(
                onClick = onRefresh,
                enabled = !state.loading,
                shape = RoundedCornerShape(24.dp),
                color = Color.Transparent,
                contentColor = colors.text2,
                modifier = Modifier.size(48.dp).semantics { contentDescription = refresh },
            ) {
                Box(contentAlignment = Alignment.Center) { Icon(YurtIcons.Refresh, contentDescription = null, Modifier.size(22.dp)) }
            }
        },
    ) {
        if (state.message != null) Banner(state.message)
        Text(stringResource(R.string.activity_intro), Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = colors.text2)
        if (state.rows.isNotEmpty()) {
            val locale = currentLocale()
            Text(
                stringResource(
                    R.string.activity_total,
                    formatMegabytes(state.rows.sumOf { it.downloadMb }.toDouble(), locale),
                    formatMegabytes(state.rows.sumOf { it.uploadMb }.toDouble(), locale),
                ),
                Modifier.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        ShowEmptyToggle(state.showEmpty, onShowEmptyChange)
        if (state.showEmptyState) {
            Text(
                stringResource(R.string.activity_empty),
                Modifier.fillMaxWidth().padding(vertical = 24.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.text2,
            )
        }
        if (state.rows.isNotEmpty()) {
            GroupCard {
                state.rows.forEachIndexed { i, row ->
                    if (i > 0) RowDivider()
                    ActivityRowItem(row, open = row.loginTime == state.openSessionTime)
                }
            }
        }
        if (state.hasMore) {
            PillButton(
                stringResource(if (state.loadingMore) R.string.activity_loading else R.string.activity_more),
                onLoadMore,
                Modifier.fillMaxWidth(),
                kind = PillKind.OUTLINE,
                enabled = !state.loadingMore && !state.loading,
            )
        }
        val total = state.total
        Text(
            if (total != null) {
                stringResource(R.string.activity_shown, minOf(state.loadedPages * 10, total), total)
            } else {
                stringResource(R.string.activity_footer)
            },
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = colors.text3,
        )
    }
}

@Composable
private fun Banner(message: Int) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, YurtNetTheme.colors.warn),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            stringResource(message),
            Modifier.padding(12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun ShowEmptyToggle(checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.activity_show_empty), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        YSwitch(checked)
    }
}

@Composable
private fun ActivityRowItem(row: ActivityRow, open: Boolean) {
    val colors = YurtNetTheme.colors
    val locale = currentLocale()
    val timeFormat = remember(locale) { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale) }
    val dateFormat = remember(locale) { DateTimeFormatter.ofPattern("d MMM", locale) }
    val today = remember { java.time.LocalDate.now() }
    val date = row.loginTime.toLocalDate()
    val day = when (date) {
        today -> stringResource(R.string.activity_day_today)
        today.minusDays(1) -> stringResource(R.string.activity_day_yesterday)
        else -> dateFormat.format(date)
    }
    val start = timeFormat.format(row.loginTime)
    // "Bugün 12:28 – 12:29": when it started and (login time + duration) when it ended; "– şimdi" while still open.
    val range = if (open || row.durationSec == null) {
        stringResource(R.string.activity_range_open, day, start)
    } else {
        // An end on another calendar day says which ("14 Ara 05:31"), so "Dün 16:24 – 05:31" cannot be misread.
        val end = row.loginTime.plusSeconds(row.durationSec!!)
        val endText = if (end.toLocalDate() == date) timeFormat.format(end) else dateFormat.format(end.toLocalDate()) + " " + timeFormat.format(end)
        stringResource(R.string.activity_range, day, start, endText)
    }
    val transfer = stringResource(
        R.string.activity_transfer,
        formatMegabytes(row.downloadMb.toDouble(), locale),
        formatMegabytes(row.uploadMb.toDouble(), locale),
    )
    val duration = row.durationSec?.let { formatDuration(it, durationUnits()) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(range, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(transfer, style = MaterialTheme.typography.bodySmall, color = colors.text2)
        }
        if (open) {
            DurationBadge(stringResource(R.string.activity_open_session), highlighted = true)
        } else if (duration != null) {
            DurationBadge(stringResource(R.string.activity_duration_label, duration), highlighted = false)
        }
    }
}

/** The open session in the accent container; finished ones as plain grey text. */
@Composable
private fun DurationBadge(text: String, highlighted: Boolean) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (highlighted) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        contentColor = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer else YurtNetTheme.colors.text2,
    ) {
        Text(
            text,
            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
