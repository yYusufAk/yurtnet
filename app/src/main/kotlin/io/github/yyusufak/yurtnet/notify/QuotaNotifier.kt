package io.github.yyusufak.yurtnet.notify

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.yyusufak.yurtnet.MainActivity
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.AlertKind
import io.github.yyusufak.yurtnet.core.QuotaAlert
import io.github.yyusufak.yurtnet.core.QuotaAlerts
import io.github.yyusufak.yurtnet.core.formatMegabytes
import io.github.yyusufak.yurtnet.data.AppSettings
import io.github.yyusufak.yurtnet.data.SavedQuota
import io.github.yyusufak.yurtnet.data.SentAlerts
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Shows the quota alerts of a freshly fetched quota. The container calls [onQuota] for every save of the
 * quota cache, so no fetch path (home screen, reconnect service, ...) is left out.
 *
 * [show] returns whether the notification was really posted; an alert that could not be posted (no
 * notification permission, notifications off) is not marked as sent, so it can still appear later.
 */
class QuotaNotifier(
    private val enabled: suspend () -> Boolean,
    private val thresholdGb: suspend () -> Int,
    private val sent: SentAlerts,
    private val show: (QuotaAlert) -> Boolean,
) {
    private val mutex = Mutex()

    suspend fun onQuota(saved: SavedQuota) = mutex.withLock {
        if (!enabled()) return
        val due = QuotaAlerts.due(saved.state.quotas, sent.keys(saved.profileId), thresholdGb())
        if (due.isEmpty()) return
        val shown = due.filter { show(it) }
        sent.add(saved.profileId, shown.map { it.key })
    }

    companion object {
        const val CHANNEL_ID = "quota"
        private const val GENERAL_ID = 10
        private const val SOCIAL_ID = 11

        fun create(context: Context, settings: AppSettings, sent: SentAlerts): QuotaNotifier {
            val app = context.applicationContext
            return QuotaNotifier(
                enabled = { settings.quotaAlerts.first() },
                thresholdGb = { settings.quotaAlertGb.first() },
                sent = sent,
                show = { post(app, it) },
            )
        }

        private fun text(context: Context, alert: QuotaAlert): String = when (alert.kind) {
            AlertKind.GENERAL_LOW ->
                context.getString(R.string.notif_quota_low, formatMegabytes(alert.remainingMb, context.resources.configuration.locales[0]))
            AlertKind.SOCIAL_EMPTY -> context.getString(R.string.notif_quota_social_empty)
        }

        /**
         * Registers the channel with the current language's name and description. Calling it again for an existing
         * channel only updates those two (the user's importance choice is kept), so a language switch is picked up.
         */
        fun ensureChannel(context: Context) {
            NotificationManagerCompat.from(context).createNotificationChannel(
                NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                    .setName(context.getString(R.string.notif_channel_quota))
                    .setDescription(context.getString(R.string.notif_channel_quota_desc))
                    .build(),
            )
        }

        private fun post(context: Context, alert: QuotaAlert): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }
            val manager = NotificationManagerCompat.from(context)
            if (!manager.areNotificationsEnabled()) return false
            ensureChannel(context)
            val message = text(context, alert)
            val id = if (alert.kind == AlertKind.SOCIAL_EMPTY) SOCIAL_ID else GENERAL_ID
            val tap = PendingIntent.getActivity(
                context,
                id,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_wifi)
                .setContentTitle(context.getString(R.string.app_name))
                .setContentText(message)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setContentIntent(tap)
                .build()
            return try {
                manager.notify(id, n)
                true
            } catch (e: SecurityException) {
                false
            }
        }
    }
}
