package io.github.yyusufak.yurtnet.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Settings
import io.github.yyusufak.yurtnet.MainActivity
import io.github.yyusufak.yurtnet.R

/** Notification channels and the two notifications of the reconnect service. Never contains TC or password. */
object StatusNotification {
    const val STATUS_ID = 1
    private const val ALERT_ID = 2
    private const val DEVICE_LIMIT_ID = 6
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
        ServiceStatus.DeviceLimitHeld -> context.getString(R.string.notif_device_limit_held)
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

    /** False when the user turned the ongoing status notification off in the system settings; the service runs on either way. */
    fun isStatusShown(context: Context): Boolean {
        ensureChannels(context)
        val m = manager(context)
        return m.areNotificationsEnabled() &&
            m.getNotificationChannel(CHANNEL_STATUS)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    /**
     * The system screens where the status notification can be turned off, best first. An app cannot hide the
     * notification of its own foreground service; only the user can, per channel, so alerts and meals stay on.
     */
    fun statusSettings(context: Context): List<Intent> {
        ensureChannels(context)
        return listOf(
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL_STATUS),
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
            Intent(Settings.ACTION_SETTINGS),
        )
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

    /**
     * "Giriş reddedildi, oto-bağlanma durdu": the portal refused the login and it is not a recognised wrong password
     * (it could be a locked account), so nothing retries by itself. Same id as [showWrongPassword]: one of them at a time.
     */
    fun showLoginRejected(context: Context) {
        ensureChannels(context)
        val n = Notification.Builder(context, CHANNEL_ALERT)
            .setSmallIcon(R.drawable.ic_stat_wifi)
            .setContentTitle(context.getString(R.string.notif_login_rejected))
            .setContentText(context.getString(R.string.notif_login_rejected_text))
            .setStyle(Notification.BigTextStyle().bigText(context.getString(R.string.notif_login_rejected_text)))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_ERROR)
            .setContentIntent(openApp(context))
            .build()
        manager(context).notify(ALERT_ID, n)
    }

    fun cancelWrongPassword(context: Context) = manager(context).cancel(ALERT_ID)

    /**
     * "Hesabın başka bir cihazda açık". One per episode: the loop remembers that it posted, and while the
     * notification is still there (another process, the closed-app worker) nothing is posted again. It is
     * cancelled by the next successful login ([cancelDeviceLimit]). Never contains TC, password or MAC.
     */
    fun showDeviceLimit(context: Context) {
        val m = manager(context)
        if (m.activeNotifications.any { it.id == DEVICE_LIMIT_ID }) return
        ensureChannels(context)
        val text = context.getString(R.string.notif_device_limit)
        val n = Notification.Builder(context, CHANNEL_ALERT)
            .setSmallIcon(R.drawable.ic_stat_wifi)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .setContentIntent(openApp(context))
            .build()
        m.notify(DEVICE_LIMIT_ID, n)
    }

    fun cancelDeviceLimit(context: Context) = manager(context).cancel(DEVICE_LIMIT_ID)

    /** The language the channels were last registered in: a language switch registers them again (names and descriptions only). */
    @Volatile
    private var channelsLocale: String? = null

    fun ensureChannels(context: Context) {
        val locale = context.resources.configuration.locales.toLanguageTags()
        if (channelsLocale == locale) return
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
        channelsLocale = locale
    }

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
