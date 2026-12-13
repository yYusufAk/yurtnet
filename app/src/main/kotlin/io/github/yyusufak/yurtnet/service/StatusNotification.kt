package io.github.yyusufak.yurtnet.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import io.github.yyusufak.yurtnet.MainActivity
import io.github.yyusufak.yurtnet.R

/** Notification channels and the two notifications of the reconnect service. Never contains TC or password. */
object StatusNotification {
    const val STATUS_ID = 1
    private const val ALERT_ID = 2
    const val AUTO_LOGIN_ID = 5
    private const val CHANNEL_STATUS = "status"
    private const val CHANNEL_ALERT = "alert"

    fun text(context: Context, status: ServiceStatus): String = when (status) {
        ServiceStatus.Checking -> context.getString(R.string.status_checking)
        is ServiceStatus.Connected ->
            if (status.latencyMs != null) {
                context.getString(R.string.notif_connected_ms, status.latencyMs)
            } else {
                context.getString(R.string.notif_connected)
            }
        ServiceStatus.LoggingIn -> context.getString(R.string.notif_logging_in)
        ServiceStatus.RetryLater -> context.getString(R.string.notif_retry_later)
        ServiceStatus.NotOnGsb -> context.getString(R.string.notif_not_on_gsb)
    }

    /** The ongoing notification the foreground service must show. */
    fun status(context: Context, status: ServiceStatus): Notification {
        ensureChannels(context)
        return Notification.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_stat_wifi)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(text(context, status))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setContentIntent(openApp(context))
            .build()
    }

    /** Shown only while the closed-app login runs as an expedited foreground job (Android 8-11). */
    fun autoLogin(context: Context): Notification {
        ensureChannels(context)
        return Notification.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_stat_wifi)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(R.string.notif_auto_login))
            .setOngoing(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .build()
    }

    fun updateStatus(context: Context, status: ServiceStatus) {
        manager(context).notify(STATUS_ID, status(context, status))
    }

    fun cancelStatus(context: Context) = manager(context).cancel(STATUS_ID)

    /**
     * "Şifre hatalı, oto-bağlanma durdu". Separate id and channel so it outlives the service's own
     * notification. Without the notification permission the system drops it silently.
     */
    fun showWrongPassword(context: Context) {
        ensureChannels(context)
        val n = Notification.Builder(context, CHANNEL_ALERT)
            .setSmallIcon(R.drawable.ic_stat_wifi)
            .setContentTitle(context.getString(R.string.notif_wrong_password))
            .setContentText(context.getString(R.string.notif_wrong_password_text))
            .setStyle(Notification.BigTextStyle().bigText(context.getString(R.string.notif_wrong_password_text)))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_ERROR)
            .setContentIntent(openApp(context))
            .build()
        manager(context).notify(ALERT_ID, n)
    }

    fun cancelWrongPassword(context: Context) = manager(context).cancel(ALERT_ID)

    @Volatile
    private var channelsCreated = false

    private fun ensureChannels(context: Context) {
        if (channelsCreated) return
        val m = manager(context)
        m.createNotificationChannel(
            NotificationChannel(
                CHANNEL_STATUS,
                context.getString(R.string.notif_channel_status),
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = context.getString(R.string.notif_channel_status_desc) },
        )
        m.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ALERT,
                context.getString(R.string.notif_channel_alert),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = context.getString(R.string.notif_channel_alert_desc) },
        )
        channelsCreated = true
    }

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
