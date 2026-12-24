package io.github.yyusufak.yurtnet.ui.settings

import android.app.AppOpsManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.Process
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState

/**
 * What the user has already allowed for running in the background. [autostart] is null where the phone has no such
 * switch and false also when its state cannot be read: a tick is shown only for what is known to be on.
 */
data class BackgroundPermits(val autostart: Boolean?, val batteryExempt: Boolean) {
    val allSet: Boolean get() = autostart != false && batteryExempt

    companion object {
        fun read(context: Context): BackgroundPermits = BackgroundPermits(
            autostart = if (AutostartGuide.appliesTo(Build.MANUFACTURER, Build.BRAND)) miuiAutostart(context) else null,
            batteryExempt = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName),
        )

        /** MIUI keeps "Otomatik başlatma" as an app op of its own, for which Android has no public name. */
        private const val MIUI_OP_AUTOSTART = 10008

        private fun miuiAutostart(context: Context): Boolean = try {
            val int = Int::class.javaPrimitiveType
            AppOpsManager::class.java.getMethod("checkOpNoThrow", int, int, String::class.java)
                .invoke(context.getSystemService(AppOpsManager::class.java), MIUI_OP_AUTOSTART, Process.myUid(), context.packageName) ==
                AppOpsManager.MODE_ALLOWED
        } catch (e: ReflectiveOperationException) {
            false
        } catch (e: RuntimeException) {
            false
        }
    }
}

/** The permits as they are now; read again whenever the user comes back from a system screen. */
@Composable
fun rememberBackgroundPermits(): BackgroundPermits {
    val context = LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var permits by remember { mutableStateOf(BackgroundPermits.read(context)) }
    LaunchedEffect(lifecycle) { if (lifecycle == Lifecycle.State.RESUMED) permits = BackgroundPermits.read(context) }
    return permits
}
