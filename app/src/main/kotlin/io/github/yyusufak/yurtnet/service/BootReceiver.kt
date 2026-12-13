package io.github.yyusufak.yurtnet.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Re-creates the [WifiWatch] registration, which the system drops on reboot and on app update.
 *
 * Exported (it must receive system broadcasts) but only for two protected broadcasts that the platform lets
 * nobody but the system send, so another app cannot spoof them; the action is checked anyway. Not
 * directBootAware, so LOCKED_BOOT_COMPLETED is not needed: BOOT_COMPLETED comes once the user has unlocked, which is also when
 * the encrypted profile store and DataStore are readable. The registration itself is done by the worker (which
 * reads the setting asynchronously); the enqueue itself runs off the main thread under goAsync.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED ->
                enqueueOffMainThread(context, reregister = true)
            else -> Unit
        }
    }
}
