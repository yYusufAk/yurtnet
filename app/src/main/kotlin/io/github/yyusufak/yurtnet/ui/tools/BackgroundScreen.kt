package io.github.yyusufak.yurtnet.ui.tools

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.ui.YurtIcons
import io.github.yyusufak.yurtnet.ui.components.PillButton
import io.github.yyusufak.yurtnet.ui.components.PillKind
import io.github.yyusufak.yurtnet.ui.components.SubScreen
import io.github.yyusufak.yurtnet.ui.components.YCard
import io.github.yyusufak.yurtnet.ui.settings.AutostartGuide
import io.github.yyusufak.yurtnet.ui.settings.rememberBackgroundPermits
import io.github.yyusufak.yurtnet.ui.startSafely
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme

/**
 * What keeps the system from stopping the app, which would silence the closed-app login: on Xiaomi the autostart
 * permission, everywhere the battery optimization list. Both buttons only open system screens (no permission asked);
 * a step that is already done shows a tick instead.
 */
@Composable
fun BackgroundScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val xiaomi = AutostartGuide.appliesTo(Build.MANUFACTURER, Build.BRAND)
    val permits = rememberBackgroundPermits()
    SubScreen(R.string.nav_bg, onBack) {
        Text(stringResource(R.string.closed_text), Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyLarge, color = YurtNetTheme.colors.text2)
        var step = 0
        if (xiaomi) {
            Step(++step, R.string.bg_step_autostart, R.string.autostart_text, done = permits.autostart == true) {
                startSafely(
                    context,
                    listOf(
                        // MIUI / HyperOS keep the switch in a list of their own, not in the app info.
                        Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()),
                        Intent(Settings.ACTION_SETTINGS),
                    ),
                    R.string.msg_no_app_settings,
                )
            }
        }
        Step(++step, R.string.bg_step_battery, R.string.battery_hint, done = permits.batteryExempt) {
            // Opens the list only (no REQUEST_IGNORE_BATTERY_OPTIMIZATIONS needed); some builds lack it.
            startSafely(
                context,
                listOf(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), Intent(Settings.ACTION_SETTINGS)),
                R.string.msg_no_app_settings,
            )
        }
    }
}

@Composable
private fun Step(number: Int, @StringRes title: Int, @StringRes text: Int, done: Boolean, onOpen: () -> Unit) {
    YCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(32.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    if (done) Icon(YurtIcons.Check, contentDescription = null, Modifier.size(20.dp)) else Text(number.toString(), fontWeight = FontWeight.Bold)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (done) {
                    Text(stringResource(R.string.bg_done), style = MaterialTheme.typography.bodyMedium, color = YurtNetTheme.colors.ok)
                    return@Column
                }
                Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = YurtNetTheme.colors.text2)
                PillButton(stringResource(R.string.bg_open), onOpen, kind = PillKind.TONAL, height = 44.dp)
            }
        }
    }
}
