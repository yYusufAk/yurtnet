package io.github.yyusufak.yurtnet.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import android.os.Build
import io.github.yyusufak.yurtnet.BuildConfig
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.ui.Route
import io.github.yyusufak.yurtnet.ui.components.GroupCard
import io.github.yyusufak.yurtnet.ui.components.NavRow
import io.github.yyusufak.yurtnet.ui.components.RowDivider
import io.github.yyusufak.yurtnet.ui.components.SectionLabel
import io.github.yyusufak.yurtnet.ui.components.SegmentedChoice
import io.github.yyusufak.yurtnet.ui.components.SwitchRow
import io.github.yyusufak.yurtnet.ui.components.TabScreen
import io.github.yyusufak.yurtnet.ui.components.YCard
import io.github.yyusufak.yurtnet.ui.openUrl
import io.github.yyusufak.yurtnet.ui.theme.ThemeMode
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme

/** The "Ayarlar" tab: short groups. The tools that used to live here (speed test, DNS, links) are in "Araçlar". */
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onAutoReconnect: (Boolean) -> Unit,
    onAutoConnectWhenClosed: (Boolean) -> Unit,
    onQuotaAlerts: (Boolean) -> Unit,
    onAutoUpdate: (Boolean) -> Unit,
    onCheckUpdate: () -> Unit,
    onTheme: (ThemeMode) -> Unit,
    onNavigate: (Route) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = YurtNetTheme.colors
    TabScreen(R.string.nav_settings, modifier) {
        SectionLabel(stringResource(R.string.settings_group_connection))
        GroupCard {
            SwitchRow(R.string.settings_auto_reconnect, R.string.settings_auto_reconnect_desc, state.autoReconnect, onAutoReconnect)
            RowDivider()
            SwitchRow(R.string.settings_auto_connect_closed, R.string.settings_auto_connect_closed_desc, state.autoConnectWhenClosed, onAutoConnectWhenClosed)
            if (state.closedAppAutoLogin) {
                RowDivider()
                val xiaomi = AutostartGuide.appliesTo(Build.MANUFACTURER, Build.BRAND)
                NavRow(
                    R.string.settings_bg_row,
                    onClick = { onNavigate(Route.BG) },
                    caption = if (state.backgroundRestricted) R.string.settings_bg_restricted else if (xiaomi) R.string.settings_bg_row_hint else R.string.battery_open,
                    captionColor = if (state.backgroundRestricted) colors.bad else if (xiaomi) colors.warn else colors.text2,
                )
            }
        }

        SectionLabel(stringResource(R.string.settings_group_account))
        GroupCard {
            NavRow(R.string.settings_profiles_row, onClick = { onNavigate(Route.PROFILES) })
            RowDivider()
            SwitchRow(R.string.settings_quota_alerts, R.string.settings_quota_alerts_desc, state.quotaAlerts, onQuotaAlerts)
        }

        SectionLabel(stringResource(R.string.settings_group_appearance))
        YCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.titleSmall)
                    SegmentedChoice(
                        options = listOf(
                            ThemeMode.SYSTEM to R.string.theme_system,
                            ThemeMode.LIGHT to R.string.theme_light,
                            ThemeMode.DARK to R.string.theme_dark,
                        ),
                        selected = state.theme,
                        onSelect = onTheme,
                    )
                }
                if (AppLanguage.selectable) LanguageChoice()
            }
        }

        SectionLabel(stringResource(R.string.update_title))
        GroupCard {
            SwitchRow(R.string.settings_auto_update, R.string.settings_auto_update_desc, state.autoUpdate, onAutoUpdate)
            RowDivider()
            UpdateRow(state.update, onCheckUpdate)
        }
        Text(
            stringResource(R.string.update_note),
            Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = colors.text3,
        )

        SectionLabel(stringResource(R.string.about_title))
        AboutCard()
    }
}

@Composable
private fun LanguageChoice() {
    val context = LocalContext.current
    var language by remember { mutableStateOf(AppLanguage.current(context)) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.settings_language), style = MaterialTheme.typography.titleSmall)
        SegmentedChoice(
            options = listOf(
                AppLanguage.SYSTEM to R.string.language_system,
                AppLanguage.TURKISH to R.string.language_tr,
                AppLanguage.ENGLISH to R.string.language_en,
            ),
            selected = language,
            onSelect = {
                language = it
                AppLanguage.apply(context, it) // the system restarts the activity in the new language
            },
        )
        Text(stringResource(R.string.settings_language_hint), style = MaterialTheme.typography.bodySmall, color = YurtNetTheme.colors.text2)
    }
}

/** "Şimdi denetle": the accent-coloured action row; shows progress while running and the last answer below it. */
@Composable
private fun UpdateRow(update: UpdateUiState, onCheck: () -> Unit) {
    val colors = YurtNetTheme.colors
    Surface(
        onClick = onCheck,
        enabled = update != UpdateUiState.Running,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(if (update == UpdateUiState.Running) R.string.update_check_running else R.string.update_check_now),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.primaryText,
                )
                if (update is UpdateUiState.Done) {
                    Text(stringResource(update.message), style = MaterialTheme.typography.bodySmall, color = colors.text2)
                }
            }
            if (update == UpdateUiState.Running) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun AboutCard() {
    val context = LocalContext.current
    GroupCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.app_name) + " · " + stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(stringResource(R.string.disclaimer_text), style = MaterialTheme.typography.bodySmall, color = YurtNetTheme.colors.text2)
            Text(stringResource(R.string.about_license), style = MaterialTheme.typography.bodySmall, color = YurtNetTheme.colors.text2)
        }
        RowDivider()
        Surface(onClick = { openUrl(context, SettingsLinks.GITHUB) }, color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(R.string.about_github),
                Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 14.dp),
                style = MaterialTheme.typography.titleSmall,
                color = YurtNetTheme.colors.primaryText,
            )
        }
    }
}
