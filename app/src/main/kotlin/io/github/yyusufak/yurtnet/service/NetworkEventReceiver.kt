package io.github.yyusufak.yurtnet.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Target of [WifiWatch]'s PendingIntent (manifest: exported=false; the system sends it with our own identity, so
 * no other app needs to reach it). It reads nothing from the intent: whatever arrives, it only enqueues the
 * expedited [AutoLoginWorker], which decides everything itself. No goAsync needed: enqueueing is quick.
 */
class NetworkEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        AutoLoginWorker.enqueue(context)
    }
}
