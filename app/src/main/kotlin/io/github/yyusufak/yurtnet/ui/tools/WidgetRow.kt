package io.github.yyusufak.yurtnet.ui.tools

import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.ui.YurtIcons
import io.github.yyusufak.yurtnet.ui.settings.AutostartGuide
import io.github.yyusufak.yurtnet.ui.startSafely
import io.github.yyusufak.yurtnet.widget.WidgetPin
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "Widget'ı ana ekrana ekle". Always shown: MIUI keeps listing a widget after the user removed it, so "already added"
 * cannot be trusted.
 */
@Composable
internal fun WidgetRow() {
    val context = LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var idsBefore by remember { mutableStateOf<Set<Int>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    // The launcher answers neither way, so look again once we are back in front (its own dialog may be over us).
    LaunchedEffect(idsBefore, lifecycle) {
        val before = idsBefore ?: return@LaunchedEffect
        if (lifecycle != Lifecycle.State.RESUMED) return@LaunchedEffect
        val added = withTimeoutOrNull(WIDGET_CHECK_MS) {
            while ((WidgetPin.ids(context) - before).isEmpty()) delay(100)
            true
        } ?: false
        if (added) Toast.makeText(context, R.string.widget_add_done, Toast.LENGTH_LONG).show() else failed = true
        attempt++
        idsBefore = null
    }
    // A fresh row after every try: the launcher's screen comes up in the middle of the touch effect, which then stays on.
    key(attempt) {
        ToolRow(YurtIcons.Widget, R.string.widget_add_row, if (idsBefore != null) R.string.widget_adding else R.string.widget_add_desc) {
            if (idsBefore == null) {
                val before = WidgetPin.ids(context)
                if (WidgetPin.request(context)) idsBefore = before else failed = true
            }
        }
    }
    if (failed) WidgetFailedDialog(onDismiss = { failed = false })
}

private const val WIDGET_CHECK_MS = 1_500L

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
