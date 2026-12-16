package io.github.yyusufak.yurtnet.notify

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.yyusufak.yurtnet.AppContainer
import io.github.yyusufak.yurtnet.MainActivity
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.YurtNetApp
import io.github.yyusufak.yurtnet.core.Favorites
import io.github.yyusufak.yurtnet.core.nextDailyAt
import io.github.yyusufak.yurtnet.data.MealKind
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZonedDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "Bu akşam yemekte ne var" notifications: one alarm per meal, set for the next time the user's chosen time comes
 * round and set again after it fired. Alarms do not survive a reboot or an app update, and a clock change moves
 * them, so [sync] also runs on app start and from [MealAlarmReceiver] on those broadcasts.
 */
object MealReminders {
    const val CHANNEL_ID = "meals"
    const val ACTION_FIRE = "io.github.yyusufak.yurtnet.MEAL_REMINDER"
    const val EXTRA_KIND = "kind"

    /** Sets or cancels both alarms according to the settings. Safe to call any number of times. */
    suspend fun sync(context: Context, container: AppContainer) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        for (kind in MealKind.entries) {
            val reminder = container.mealPrefs.reminder(kind).first()
            val intent = pendingIntent(context, kind)
            if (!reminder.enabled) {
                alarms.cancel(intent)
                continue
            }
            val at = nextDailyAt(ZonedDateTime.now(), reminder.time).toInstant().toEpochMilli()
            val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
            try {
                if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
                else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
            } catch (e: SecurityException) {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent) // exact alarms were just taken away
            }
        }
    }

    private fun pendingIntent(context: Context, kind: MealKind): PendingIntent = PendingIntent.getBroadcast(
        context,
        kind.ordinal,
        Intent(context, MealAlarmReceiver::class.java).setAction(ACTION_FIRE).putExtra(EXTRA_KIND, kind.name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Posts today's [kind] if there is a menu for it; with no city or no menu nothing is shown. */
    suspend fun show(context: Context, container: AppContainer, kind: MealKind) {
        if (!container.mealPrefs.reminder(kind).first().enabled) return
        val city = container.menuSettings.city.first() ?: return
        val today = LocalDate.now()
        val month = YearMonth.from(today)
        var day = container.menuRepository.local(city, month)?.days?.get(today)
        if (day == null) {
            withTimeoutOrNull(6_000) { container.menuRepository.refresh(city, month) }
            day = container.menuRepository.local(city, month)?.days?.get(today)
        }
        val meal = (if (kind == MealKind.DINNER) day?.dinner else day?.breakfast) ?: return
        val favorites = Favorites.inMeal(meal, container.mealPrefs.favorites.first())
        val lines = meal.labels().toMutableList()
        val summary = if (favorites.isEmpty()) lines.take(2).joinToString(", ") else
            context.getString(R.string.notif_meal_favorite, favorites.joinToString(", "))
        if (favorites.isNotEmpty()) {
            lines.add(0, summary)
            lines.add(1, "")
        }
        post(
            context,
            id = 30 + kind.ordinal,
            title = context.getString(if (kind == MealKind.DINNER) R.string.notif_meal_dinner else R.string.notif_meal_breakfast),
            text = summary,
            big = lines.joinToString("\n"),
        )
    }

    fun ensureChannel(context: Context) {
        NotificationManagerCompat.from(context).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.notif_channel_meals))
                .setDescription(context.getString(R.string.notif_channel_meals_desc))
                .build(),
        )
    }

    private fun post(context: Context, id: Int, title: String, text: String, big: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        ensureChannel(context)
        val tap = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_wifi)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(big))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setTimeoutAfter(6 * 60 * 60 * 1000L) // yesterday's dinner is of no interest
            .setContentIntent(tap)
            .build()
        try {
            manager.notify(id, n)
        } catch (e: SecurityException) {
            // permission withdrawn between the check and here
        }
    }
}

/**
 * Fires for our own alarms, and re-arms them after a reboot, an app update or a clock change. Exported for those
 * system broadcasts; all it can be made to do is re-read the settings and, for [MealReminders.ACTION_FIRE], show
 * today's public menu if that reminder is on.
 */
class MealAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != MealReminders.ACTION_FIRE && action !in SYSTEM_ACTIONS) return
        val kind = MealKind.entries.firstOrNull { it.name == intent.getStringExtra(MealReminders.EXTRA_KIND) }
        val app = context.applicationContext as YurtNetApp
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (action == MealReminders.ACTION_FIRE && kind != null) MealReminders.show(app, app.container, kind)
                MealReminders.sync(app, app.container)
            } catch (e: Exception) {
                // A reminder that cannot be shown or re-armed is re-armed at the next app start.
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val SYSTEM_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
        )
    }
}
