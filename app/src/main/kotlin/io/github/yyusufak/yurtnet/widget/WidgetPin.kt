package io.github.yyusufak.yurtnet.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context

/** Puts the quota widget on the home screen from inside the app; the launcher asks the user to confirm. */
object WidgetPin {
    private fun provider(context: Context) = ComponentName(context, QuotaWidgetReceiver::class.java)

    /** The widgets the system knows of. It may still list removed ones (MIUI does), so only a new id says something. */
    fun ids(context: Context): Set<Int> =
        AppWidgetManager.getInstance(context).getAppWidgetIds(provider(context)).toSet()

    /**
     * False when the launcher cannot do it. True only means the request was passed on: MIUI drops it silently while
     * its "home screen shortcuts" permission is off, so the caller compares [ids] afterwards.
     */
    fun request(context: Context): Boolean {
        val manager = AppWidgetManager.getInstance(context)
        return try {
            manager.isRequestPinAppWidgetSupported && manager.requestPinAppWidget(provider(context), null, null)
        } catch (e: IllegalStateException) {
            false // the app is not in the foreground any more
        }
    }
}
