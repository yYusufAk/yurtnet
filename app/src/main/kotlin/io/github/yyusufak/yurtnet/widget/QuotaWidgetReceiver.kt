package io.github.yyusufak.yurtnet.widget

import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

/**
 * Not exported (see the manifest): only the system's widget service delivers the widget broadcasts, and it only
 * asks Glance to redraw from the cache without any network request.
 */
class QuotaWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuotaWidget()
}
