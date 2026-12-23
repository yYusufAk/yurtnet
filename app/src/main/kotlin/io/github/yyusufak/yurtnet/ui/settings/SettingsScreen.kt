package io.github.yyusufak.yurtnet.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import android.app.TimePickerDialog
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.shape.RoundedCornerShape
import io.github.yyusufak.yurtnet.data.MealKind
import io.github.yyusufak.yurtnet.data.Reminder
import java.time.LocalTime
import kotlinx.coroutines.delay
import io.github.yyusufak.yurtnet.BuildConfig
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.QuotaAlerts
import io.github.yyusufak.yurtnet.service.StatusNotification
import io.github.yyusufak.yurtnet.ui.Route
import io.github.yyusufak.yurtnet.ui.components.GroupCard
import io.github.yyusufak.yurtnet.ui.components.NavRow
import io.github.yyusufak.yurtnet.ui.components.RowDivider
import io.github.yyusufak.yurtnet.ui.components.SectionLabel
import io.github.yyusufak.yurtnet.ui.components.SegmentedChoice
import io.github.yyusufak.yurtnet.ui.components.SegmentedTextChoice
import io.github.yyusufak.yurtnet.ui.components.SwitchRow
import io.github.yyusufak.yurtnet.ui.components.TabScreen
import io.github.yyusufak.yurtnet.ui.components.YCard
import io.github.yyusufak.yurtnet.ui.openUrl
import io.github.yyusufak.yurtnet.ui.shareText
import io.github.yyusufak.yurtnet.ui.startSafely
import io.github.yyusufak.yurtnet.ui.theme.ThemeMode
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme
import io.github.yyusufak.yurtnet.widget.WidgetPin

/** The "Ayarlar" tab: short groups. The tools that used to live here (speed test, DNS, links) are in "Araçlar". */
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onAutoReconnect: (Boolean) -> Unit,
    onAutoConnectWhenClosed: (Boolean) -> Unit,
    onQuotaAlerts: (Boolean) -> Unit,
    onQuotaAlertGb: (Int) -> Unit,
    onAutoUpdate: (Boolean) -> Unit,
    onCheckUpdate: () -> Unit,
    onTheme: (ThemeMode) -> Unit,
    onNavigate: (Route) -> Unit,
    modifier: Modifier = Modifier,
    reminders: Map<MealKind, Reminder> = emptyMap(),
    onReminderEnabled: (MealKind, Boolean) -> Unit = { _, _ -> },
    onReminderTime: (MealKind, LocalTime) -> Unit = { _, _ -> },
) {
    val colors = YurtNetTheme.colors
    TabScreen(R.string.nav_settings, modifier) {
        ShareCard()
        WidgetCard()

        SectionLabel(stringResource(R.string.settings_group_connection))
        GroupCard {
            SwitchRow(R.string.settings_auto_reconnect, R.string.settings_auto_reconnect_desc, state.autoReconnect, onAutoReconnect)
            RowDivider()
            SwitchRow(R.string.settings_auto_connect_closed, R.string.settings_auto_connect_closed_desc, state.autoConnectWhenClosed, onAutoConnectWhenClosed)
            if (state.autoReconnect) {
                RowDivider()
                StatusNotificationRow()
            }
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
            if (state.quotaAlerts) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.settings_quota_threshold), style = MaterialTheme.typography.bodySmall, color = colors.text2)
                    SegmentedTextChoice(QuotaAlerts.THRESHOLDS_GB.map { it to "$it GB" }, state.quotaAlertGb, onQuotaAlertGb)
                }
            }
        }

        if (reminders.isNotEmpty()) {
            SectionLabel(stringResource(R.string.settings_group_meals))
            GroupCard {
                ReminderRows(MealKind.DINNER, R.string.settings_meal_dinner, reminders, onReminderEnabled, onReminderTime)
                RowDivider()
                ReminderRows(MealKind.BREAKFAST, R.string.settings_meal_breakfast, reminders, onReminderEnabled, onReminderTime)
            }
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

/** Opens the system switch of the ongoing "Bağlı" notification; the caption says how it stands, read again on return. */
@Composable
private fun StatusNotificationRow() {
    val context = LocalContext.current
    var shown by remember { mutableStateOf(StatusNotification.isStatusShown(context)) }
    LifecycleResumeEffect(Unit) {
        shown = StatusNotification.isStatusShown(context)
        onPauseOrDispose { }
    }
    NavRow(
        R.string.settings_status_notif,
        onClick = { startSafely(context, StatusNotification.statusSettings(context), R.string.msg_no_app_settings) },
        caption = if (shown) R.string.settings_status_notif_on else R.string.settings_status_notif_off,
    )
}

@Composable
private fun ShareCard() {
    val context = LocalContext.current
    val message = stringResource(R.string.share_message, SettingsLinks.DOWNLOAD)
    GroupCard {
        NavRow(R.string.share_row, onClick = { shareText(context, message) }, caption = R.string.share_row_desc)
    }
}

/** "Widget'ı ana ekrana ekle". Always shown: MIUI keeps listing a widget after the user removed it, so "already added" cannot be trusted. */
@Composable
private fun WidgetCard() {
    val context = LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var idsBefore by remember { mutableStateOf<Set<Int>?>(null) }
    var failed by remember { mutableStateOf(false) }
    // The launcher answers neither way, so look again once we are back in front (its own dialog may be over us).
    LaunchedEffect(idsBefore, lifecycle) {
        val before = idsBefore ?: return@LaunchedEffect
        if (lifecycle != Lifecycle.State.RESUMED) return@LaunchedEffect
        delay(WIDGET_CHECK_MS)
        if ((WidgetPin.ids(context) - before).isNotEmpty()) {
            Toast.makeText(context, R.string.widget_add_done, Toast.LENGTH_LONG).show()
        } else {
            failed = true
        }
        idsBefore = null
    }
    GroupCard {
        NavRow(
            R.string.widget_add_row,
            onClick = {
                val before = WidgetPin.ids(context)
                if (WidgetPin.request(context)) idsBefore = before else failed = true
            },
            caption = R.string.widget_add_desc,
        )
    }
    if (failed) WidgetFailedDialog(onDismiss = { failed = false })
}

private const val WIDGET_CHECK_MS = 1_200L

/** Why nothing was added: on Xiaomi nearly always its own permission, which only the user can switch on. */
@Composable
private fun WidgetFailedDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val xiaomi = AutostartGuide.appliesTo(Build.MANUFACTURER, Build.BRAND)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.widget_failed_title)) },
        text = { Text(stringResource(if (xiaomi) R.string.widget_failed_xiaomi else R.string.widget_add_manual)) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    if (xiaomi) {
                        startSafely(
                            context,
                            listOf(
                                Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", context.packageName),
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()),
                            ),
                            R.string.msg_no_app_settings,
                        )
                    }
                },
            ) { Text(stringResource(if (xiaomi) R.string.widget_failed_open else R.string.disclaimer_ok)) }
        },
        dismissButton = if (xiaomi) {
            { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
        } else {
            null
        },
    )
}

/** One meal's switch and, while it is on, the row that opens the clock to pick its time. */
@Composable
private fun ReminderRows(
    kind: MealKind,
    @StringRes title: Int,
    reminders: Map<MealKind, Reminder>,
    onEnabled: (MealKind, Boolean) -> Unit,
    onTime: (MealKind, LocalTime) -> Unit,
) {
    val reminder = reminders[kind] ?: return
    SwitchRow(title, null, reminder.enabled, { onEnabled(kind, it) })
    if (!reminder.enabled) return
    val context = LocalContext.current
    Surface(
        onClick = {
            TimePickerDialog(context, { _, h, m -> onTime(kind, LocalTime.of(h, m)) }, reminder.time.hour, reminder.time.minute, true).show()
        },
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.settings_meal_time), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = YurtNetTheme.colors.text2)
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Text(
                    "%02d:%02d".format(reminder.time.hour, reminder.time.minute),
                    Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.titleSmall,
                    color = YurtNetTheme.colors.primaryText,
                )
            }
        }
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
        enabled = update != UpdateUiState.Running && update != UpdateUiState.Downloading,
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
                    stringResource(
                        when (update) {
                            UpdateUiState.Running -> R.string.update_check_running
                            UpdateUiState.Downloading -> R.string.update_check_downloading
                            else -> R.string.update_check_now
                        },
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.primaryText,
                )
                if (update is UpdateUiState.Done) {
                    Text(stringResource(update.message), style = MaterialTheme.typography.bodySmall, color = colors.text2)
                }
            }
            if (update == UpdateUiState.Running || update == UpdateUiState.Downloading) {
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
