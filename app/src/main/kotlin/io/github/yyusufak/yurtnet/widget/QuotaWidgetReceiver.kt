package io.github.yyusufak.yurtnet.widget

import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

/**
 * Exported because the launcher's APPWIDGET_UPDATE (and the other widget broadcasts, protected ones) must reach
 * it; it only asks Glance to redraw from the cache and makes no network request.
 */
class QuotaWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuotaWidget()
}
