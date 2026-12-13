package io.github.yyusufak.yurtnet.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import io.github.yyusufak.yurtnet.YurtNetApp
import io.github.yyusufak.yurtnet.service.AutoLoginWorker

/**
 * The widget's Bağlan button. It only queues the one-shot expedited [AutoLoginWorker] run in manual mode
 * (an explicit user connect: it lifts Kes and the automatic back-off, but never logs in with a locked
 * profile); the widget itself makes no network request, and the worker redraws it when it is done.
 */
class ConnectAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext
        // "Bağlanıyor…" until the run ends; the container lifts it by itself after 2 minutes if the run never reports.
        (app as YurtNetApp).container.setWidgetStatus(WidgetStatus.CONNECTING, clearAfterMs = CONNECTING_MAX_MS)
        AutoLoginWorker.enqueueManual(app)
    }

    private companion object {
        const val CONNECTING_MAX_MS = 120_000L
    }
}
