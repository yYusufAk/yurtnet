package io.github.yyusufak.yurtnet.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.net.toUri
import io.github.yyusufak.yurtnet.R

/** The update notifications. They never carry anything but fixed texts. */
object UpdateNotification {
    private const val READY_ID = 3
    const val CHECKING_ID = 4
    private const val CHANNEL_READY = "update_ready"

    /** Up to 1.0.7: low importance, so the question sat unseen among the silent notifications. */
    private const val CHANNEL_READY_OLD = "update"
    private const val CHANNEL_CHECKING = "update_check"

    /** "YurtNet güncellemesi hazır, kurmak için dokun": tapping opens the system's install confirmation. */
    fun showReady(context: Context, confirm: Intent, quiet: Boolean = false) {
        val tap = PendingIntent.getActivity(
            context,
            READY_ID,
            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        show(context, R.string.notif_update_ready, tap, if (quiet) CHANNEL_CHECKING else CHANNEL_READY)
    }

    /** The app may not install packages yet: tapping opens "install unknown apps" for this app only. */
    fun showNeedsPermission(context: Context) {
        val tap = PendingIntent.getActivity(
            context,
            READY_ID,
            unknownAppsSettings(context),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        show(context, R.string.notif_update_permission, tap)
    }

    /** The system's "install unknown apps" screen for this app only. */
    fun unknownAppsSettings(context: Context): Intent = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        "package:${context.packageName}".toUri(),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun cancelReady(context: Context) = manager(context).cancel(READY_ID)

    /** Shown only while an expedited check runs as a foreground service (Android 8-11). */
    fun checking(context: Context): Notification {
        ensureChannels(context)
        return Notification.Builder(context, CHANNEL_CHECKING)
            .setSmallIcon(R.drawable.ic_stat_wifi)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(R.string.notif_update_checking))
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .build()
    }

    private fun show(context: Context, @androidx.annotation.StringRes text: Int, tap: PendingIntent, channel: String = CHANNEL_READY) {
        ensureChannels(context)
        val message = context.getString(text)
        val n = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_wifi)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_RECOMMENDATION)
            .setContentIntent(tap)
            .build()
        manager(context).notify(READY_ID, n)
    }

    fun ensureChannels(context: Context) {
        val m = manager(context)
        // An existing channel cannot be made louder, hence the new one. Whoever had switched the old one off keeps it off.
        val old = m.getNotificationChannel(CHANNEL_READY_OLD)
        val importance = if (old?.importance == NotificationManager.IMPORTANCE_NONE) old.importance else NotificationManager.IMPORTANCE_HIGH
        m.createNotificationChannel(
            NotificationChannel(
                CHANNEL_READY,
                context.getString(R.string.notif_channel_update),
                importance,
            ).apply { description = context.getString(R.string.notif_channel_update_desc) },
        )
        if (old != null) m.deleteNotificationChannel(CHANNEL_READY_OLD)
        m.createNotificationChannel(
            NotificationChannel(
                CHANNEL_CHECKING,
                context.getString(R.string.notif_channel_update_check),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)
}
