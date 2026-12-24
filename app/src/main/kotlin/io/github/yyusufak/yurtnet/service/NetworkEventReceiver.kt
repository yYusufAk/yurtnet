package io.github.yyusufak.yurtnet.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Target of [WifiWatch]'s PendingIntent (manifest: exported=false; the system sends it with our own identity, so
 * no other app needs to reach it). It reads nothing from the intent: whatever arrives, it only enqueues the
 * expedited [AutoLoginWorker], which decides everything itself. The enqueue (WorkManager's first use in a fresh
 * process) runs on a background thread under goAsync, off the main thread.
 */
class NetworkEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        WifiWatch.onFired()
        enqueueOffMainThread(context, boot = false)
    }
}

/** Enqueues [AutoLoginWorker] on the IO dispatcher; the broadcast stays alive until that is done. */
internal fun BroadcastReceiver.enqueueOffMainThread(context: Context, boot: Boolean) {
    val pending = goAsync()
    val app = context.applicationContext
    CoroutineScope(Dispatchers.IO).launch {
        try {
            AutoLoginWorker.enqueue(app, boot)
        } finally {
            pending.finish()
        }
    }
}
