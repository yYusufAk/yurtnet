package io.github.yyusufak.yurtnet.ui.settings

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.StringRes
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
import androidx.compose.foundation.background
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.yyusufak.yurtnet.BuildConfig
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.speed.SpeedPhase
import io.github.yyusufak.yurtnet.ui.theme.ThemeMode
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onAutoReconnect: (Boolean) -> Unit,
    onAutoConnectWhenClosed: (Boolean) -> Unit,
    onQuotaAlerts: (Boolean) -> Unit,
    onAutoUpdate: (Boolean) -> Unit,
    onCheckUpdate: () -> Unit,
    onTheme: (ThemeMode) -> Unit,
    onStartSpeedTest: () -> Unit,
    onCancelSpeedTest: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // Leaving the screen ends a running test (it spends quota); rotating does not.
    DisposableEffect(Unit) {
        onDispose {
            val rotating = (context as? android.app.Activity)?.isChangingConfigurations == true
            if (!rotating) onCancelSpeedTest()
        }
    }
    Column(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.nav_back)) }
            Text(stringResource(R.string.nav_settings), style = MaterialTheme.typography.titleLarge)
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionCard {
                SwitchRow(R.string.settings_auto_reconnect, R.string.settings_auto_reconnect_desc, state.autoReconnect, onAutoReconnect)
                SwitchRow(R.string.settings_auto_connect_closed, R.string.settings_auto_connect_closed_desc, state.autoConnectWhenClosed, onAutoConnectWhenClosed)
                if (state.closedAppAutoLogin && state.backgroundRestricted) {
                    Text(
                        stringResource(R.string.settings_bg_restricted),
                        style = MaterialTheme.typography.bodySmall,
                        color = YurtNetTheme.colors.bad,
                    )
                }
                SwitchRow(R.string.settings_quota_alerts, R.string.settings_quota_alerts_desc, state.quotaAlerts, onQuotaAlerts)
                SwitchRow(R.string.settings_auto_update, R.string.settings_auto_update_desc, state.autoUpdate, onAutoUpdate)
            }
            if (state.closedAppAutoLogin) ClosedAppCard()
            UpdateCard(state.update, onCheckUpdate)
            ThemeCard(state.theme, onTheme)
            if (AppLanguage.selectable) LanguageCard()
            SpeedCard(state.speed, onStartSpeedTest, onCancelSpeedTest)
            DnsCard()
            LinksCard()
            AboutCard()
        }
    }
}

@Composable
private fun SectionCard(title: String? = null, content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    @StringRes title: Int,
    @StringRes description: Int,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val colors = YurtNetTheme.colors
    val onSurface = MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(description), style = MaterialTheme.typography.bodySmall)
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedTrackColor = colors.ok,
                checkedThumbColor = MaterialTheme.colorScheme.surface,
                checkedBorderColor = colors.ok,
                uncheckedTrackColor = onSurface.copy(alpha = 0.12f),
                uncheckedThumbColor = onSurface.copy(alpha = 0.6f),
                uncheckedBorderColor = onSurface.copy(alpha = 0.38f),
            ),
        )
    }
}

/** Keeps the system from killing the app, which would silence the closed-app login: battery list, and on Xiaomi autostart. */
@Composable
private fun ClosedAppCard() {
    val context = LocalContext.current
    SectionCard(stringResource(R.string.closed_title)) {
        Text(stringResource(R.string.closed_text), style = MaterialTheme.typography.bodyMedium)
        if (AutostartGuide.appliesTo(Build.MANUFACTURER, Build.BRAND)) {
            Text(stringResource(R.string.autostart_text), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(
                onClick = {
                    startSafely(
                        context,
                        listOf(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()),
                            Intent(Settings.ACTION_SETTINGS),
                        ),
                        R.string.msg_no_app_settings,
                    )
                },
                Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.autostart_open)) }
        }
        Text(stringResource(R.string.battery_hint), style = MaterialTheme.typography.bodySmall)
        OutlinedButton(
            onClick = {
                // Opens the list only (no REQUEST_IGNORE_BATTERY_OPTIMIZATIONS needed); some builds lack it.
                startSafely(
                    context,
                    listOf(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), Intent(Settings.ACTION_SETTINGS)),
                    R.string.msg_no_app_settings,
                )
            },
            Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.battery_open)) }
    }
}

@Composable
private fun UpdateCard(update: UpdateUiState, onCheck: () -> Unit) {
    SectionCard(stringResource(R.string.update_title)) {
        when (update) {
            UpdateUiState.Running -> Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp, color = YurtNetTheme.colors.ok)
                Text(stringResource(R.string.update_check_running), style = MaterialTheme.typography.bodyMedium)
            }
            else -> {
                if (update is UpdateUiState.Done) {
                    Text(stringResource(update.message), style = MaterialTheme.typography.bodyMedium)
                }
                OutlinedButton(onClick = onCheck, Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.update_check_button))
                }
            }
        }
        Text(stringResource(R.string.update_note), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ThemeCard(selected: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    SectionCard(stringResource(R.string.settings_theme)) {
        ChoiceRow(
            options = listOf(
                ThemeMode.SYSTEM to R.string.theme_system,
                ThemeMode.LIGHT to R.string.theme_light,
                ThemeMode.DARK to R.string.theme_dark,
            ),
            selected = selected,
            onSelect = onSelect,
        )
    }
}

@Composable
private fun LanguageCard() {
    val context = LocalContext.current
    var language by remember { mutableStateOf(AppLanguage.current(context)) }
    SectionCard(stringResource(R.string.settings_language)) {
        ChoiceRow(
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
        Text(stringResource(R.string.settings_language_hint), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun <T> ChoiceRow(options: List<Pair<T, Int>>, selected: T, onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            FilterChip(
                selected = value == selected,
                onClick = { onSelect(value) },
                label = { Text(stringResource(label)) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            )
        }
    }
}

@Composable
private fun SpeedCard(speed: SpeedUiState, onStart: () -> Unit, onCancel: () -> Unit) {
    SectionCard(stringResource(R.string.speed_title)) {
        when (speed) {
            is SpeedUiState.Running -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp, color = YurtNetTheme.colors.ok)
                    Text(
                        stringResource(
                            when (speed.phase) {
                                SpeedPhase.PING -> R.string.speed_phase_ping
                                SpeedPhase.DOWNLOAD -> R.string.speed_phase_download
                                SpeedPhase.UPLOAD -> R.string.speed_phase_upload
                            },
                        ),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                OutlinedButton(onClick = onCancel, Modifier.fillMaxWidth()) { Text(stringResource(R.string.speed_cancel)) }
            }
            else -> {
                if (speed is SpeedUiState.Done) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.speed_ping, speed.result.pingMs), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.speed_down, speed.result.downMbps), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.speed_up, speed.result.upMbps), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.speed_used, speed.result.usedMb), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (speed is SpeedUiState.Failed) {
                    Text(stringResource(speed.message), style = MaterialTheme.typography.bodyMedium, color = YurtNetTheme.colors.bad)
                }
                Button(
                    onClick = onStart,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                ) { Text(stringResource(R.string.speed_button)) }
            }
        }
        Text(stringResource(R.string.speed_note), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun DnsCard() {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    SectionCard(stringResource(R.string.dns_title)) {
        Text(stringResource(R.string.dns_text), style = MaterialTheme.typography.bodyMedium)
        Text(SettingsLinks.ADGUARD_DNS_HOST, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.dns_steps), style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    copyText(context, SettingsLinks.ADGUARD_DNS_HOST)
                    copied = true
                },
            ) { Text(stringResource(if (copied) R.string.dns_copied else R.string.dns_copy)) }
            OutlinedButton(
                onClick = {
                    // Some builds have no wireless-settings screen: fall back to the main settings list.
                    startSafely(
                        context,
                        listOf(Intent(Settings.ACTION_WIRELESS_SETTINGS), Intent(Settings.ACTION_SETTINGS)),
                        R.string.msg_no_settings,
                    )
                },
            ) {
                Text(stringResource(R.string.dns_open_settings))
            }
        }
    }
}

@Composable
private fun LinksCard() {
    val context = LocalContext.current
    SectionCard(stringResource(R.string.links_title)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { openUrl(context, SettingsLinks.FORGOT_PASSWORD) }) {
                Text(stringResource(R.string.link_forgot_password))
            }
            OutlinedButton(onClick = { openUrl(context, SettingsLinks.CHANGE_PASSWORD) }) {
                Text(stringResource(R.string.link_change_password))
            }
        }
        Text(stringResource(R.string.links_hint), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun AboutCard() {
    val context = LocalContext.current
    SectionCard(stringResource(R.string.about_title)) {
        Text(stringResource(R.string.app_name) + " · " + stringResource(R.string.about_version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.disclaimer_text), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.about_license), style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { openUrl(context, SettingsLinks.GITHUB) }) { Text(stringResource(R.string.about_github)) }
    }
}

private fun openUrl(context: Context, url: String) =
    startSafely(context, listOf(Intent(Intent.ACTION_VIEW, url.toUri())), R.string.msg_no_browser)

/** Starts the first intent something can handle; [failure] is shown when none can. */
private fun startSafely(context: Context, intents: List<Intent>, @StringRes failure: Int) {
    for (intent in intents) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (e: ActivityNotFoundException) {
            // Try the next one.
        }
    }
    Toast.makeText(context, failure, Toast.LENGTH_SHORT).show()
}

private fun copyText(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("DNS", text))
}
