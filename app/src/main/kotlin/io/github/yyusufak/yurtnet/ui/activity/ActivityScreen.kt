package io.github.yyusufak.yurtnet.ui.activity

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import io.github.yyusufak.yurtnet.ui.currentLocale
import io.github.yyusufak.yurtnet.ui.durationUnits
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun ActivityScreen(
    state: ActivityUiState,
    onRefresh: () -> Unit,
    onShowEmptyChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.nav_back)) }
            Text(stringResource(R.string.nav_activity), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if (state.loading) {
                val loadingDescription = stringResource(R.string.activity_loading)
                CircularProgressIndicator(
                    Modifier.size(20.dp).semantics { contentDescription = loadingDescription },
                    strokeWidth = 2.dp,
                )
            }
            TextButton(onClick = onRefresh, enabled = !state.loading) { Text(stringResource(R.string.activity_refresh)) }
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.message != null) Banner(state.message)
            ShowEmptyToggle(state.showEmpty, onShowEmptyChange)
            if (state.showEmptyState) {
                Text(
                    stringResource(R.string.activity_empty),
                    Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            state.rows.forEach { row ->
                ActivityRowCard(row, open = row.loginTime == state.openSessionTime)
            }
            Text(
                stringResource(R.string.activity_footer),
                Modifier.fillMaxWidth().padding(top = 4.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun Banner(message: Int) {
    Surface(
        shape = RoundedCornerShape(12.dp),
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
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.activity_show_empty), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun ActivityRowCard(row: ActivityRow, open: Boolean) {
    val locale = currentLocale()
    val time = remember(locale) { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale) }.format(row.loginTime)
    val transfer = stringResource(
        R.string.activity_transfer,
        formatMegabytes(row.downloadMb.toDouble(), locale),
        formatMegabytes(row.uploadMb.toDouble(), locale),
    )
    val transferDescription = stringResource(
        R.string.activity_transfer_description,
        formatMegabytes(row.downloadMb.toDouble(), locale),
        formatMegabytes(row.uploadMb.toDouble(), locale),
    )
    val units = durationUnits()
    val duration = row.durationSec?.let { formatDuration(it, units) }
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(time, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (open) OpenBadge()
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    transfer,
                    Modifier.semantics { contentDescription = transferDescription },
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (duration != null) Text(duration, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun OpenBadge() {
    Surface(shape = RoundedCornerShape(50), color = YurtNetTheme.colors.ok) {
        Text(
            stringResource(R.string.activity_open_session),
            Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.surface,
        )
    }
}
