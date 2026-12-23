package io.github.yyusufak.yurtnet.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context

/** Puts the quota widget on the home screen from inside the app; the launcher asks the user to confirm. */
object WidgetPin {
    private fun provider(context: Context) = ComponentName(context, QuotaWidgetReceiver::class.java)

    fun isAdded(context: Context): Boolean =
        AppWidgetManager.getInstance(context).getAppWidgetIds(provider(context)).isNotEmpty()

    /**
     * False when the launcher cannot do it; the caller then explains the manual way. True only means the request was
     * passed on: MIUI drops it silently while its "home screen shortcuts" permission is off, so the row names the
     * manual way too.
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
