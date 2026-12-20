package ir.mygrowthworld.app

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver as AndroidBroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.datastore.preferences.core.booleanPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

internal val WEEKLY_REMINDERS_ENABLED =
    booleanPreferencesKey("weekly_reminders_enabled_v1")

internal const val ACTION_WEEKLY_PLAN_REMINDER =
    "ir.mygrowthworld.app.action.WEEKLY_PLAN_REMINDER"

private const val EXTRA_EVENT_DAY = "event_day"
private const val EXTRA_EVENT_TIME = "event_time"
private const val EXTRA_EVENT_TITLE = "event_title"
private const val EXTRA_EVENT_DATE = "event_date"
private const val REMINDER_REQUEST_CODE = 21_121
private const val NOTIFICATION_CHANNEL_ID = "weekly_plan_reminders_v1"

internal data class ScheduledWeeklyReminder(
    val item: WeeklyPlanItem,
    val scheduledAt: ZonedDateTime
)

internal fun nextWeeklyReminder(
    items: List<WeeklyPlanItem>,
    now: ZonedDateTime
): ScheduledWeeklyReminder? {
    val currentWeekday = (now.dayOfWeek.value + 1) % 7
    return items.asSequence()
        .filter { it.day in 0..6 && isValidWeeklyPlanTime(it.time) && it.title.isNotBlank() }
        .mapNotNull { item ->
            val eventTime = runCatching {
                LocalTime.parse(normalizeWeeklyPlanTime(item.time))
            }.getOrNull() ?: return@mapNotNull null

            val daysAhead = (item.day - currentWeekday + 7) % 7
            var scheduledAt = now.toLocalDate()
                .plusDays(daysAhead.toLong())
                .atTime(eventTime)
                .atZone(now.zone)
            if (!scheduledAt.isAfter(now)) {
                scheduledAt = scheduledAt.plusWeeks(1)
            }
            ScheduledWeeklyReminder(item, scheduledAt)
        }
        .minByOrNull { it.scheduledAt.toInstant() }
}

internal fun hasNotificationRuntimePermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

internal fun canPostWeeklyNotifications(context: Context): Boolean {
    if (!hasNotificationRuntimePermission(context)) return false
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    return manager.areNotificationsEnabled()
}

internal fun weeklyReminderPermissionStatus(
    context: Context,
    enabled: Boolean
): String = when {
    !enabled -> "یادآوری خاموش است."
    !hasNotificationRuntimePermission(context) ->
        "مجوز اعلان Android داده نشده است؛ برای فعال‌سازی، سوییچ را دوباره روشن کن."
    !canPostWeeklyNotifications(context) ->
        "اعلان‌های برنامه در تنظیمات Android غیرفعال شده‌اند."
    else ->
        "فعال است؛ زمان نمایش ممکن است با توجه به حالت ذخیره انرژی Android کمی جابه‌جا شود."
}

internal object WeeklyReminderScheduler {
    fun refresh(
        context: Context,
        items: List<WeeklyPlanItem>,
        enabled: Boolean,
        now: ZonedDateTime = ZonedDateTime.now()
    ) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val baseIntent = Intent(appContext, WeeklyReminderReceiver::class.java)
            .setAction(ACTION_WEEKLY_PLAN_REMINDER)
        val oldPendingIntent = PendingIntent.getBroadcast(
            appContext,
            REMINDER_REQUEST_CODE,
            baseIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (oldPendingIntent != null) {
            alarmManager.cancel(oldPendingIntent)
            oldPendingIntent.cancel()
        }

        if (!enabled) return
        val next = nextWeeklyReminder(items, now) ?: return
        val alarmIntent = Intent(appContext, WeeklyReminderReceiver::class.java)
            .setAction(ACTION_WEEKLY_PLAN_REMINDER)
            .putExtra(EXTRA_EVENT_DAY, next.item.day)
            .putExtra(EXTRA_EVENT_TIME, normalizeWeeklyPlanTime(next.item.time))
            .putExtra(EXTRA_EVENT_TITLE, next.item.title)
            .putExtra(EXTRA_EVENT_DATE, next.scheduledAt.toLocalDate().toString())
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            REMINDER_REQUEST_CODE,
            alarmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            next.scheduledAt.toInstant().toEpochMilli(),
            pendingIntent
        )
    }
}

internal class WeeklyReminderReceiver : AndroidBroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_WEEKLY_PLAN_REMINDER) return
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val preferences = appContext.dataStore.data.first()
                val enabled = preferences[WEEKLY_REMINDERS_ENABLED] ?: false
                val items = parseWeeklyPlan(preferences[WEEKLY_PLAN_KEY] ?: "")
                val day = intent.getIntExtra(EXTRA_EVENT_DAY, -1)
                val time = intent.getStringExtra(EXTRA_EVENT_TIME)
                val title = intent.getStringExtra(EXTRA_EVENT_TITLE)
                val dateText = intent.getStringExtra(EXTRA_EVENT_DATE)
                val eventDate = runCatching { dateText?.let { LocalDate.parse(it) } }.getOrNull()
                val item = items.firstOrNull {
                    it.day == day &&
                        normalizeWeeklyPlanTime(it.time) == time &&
                        it.title == title
                }

                if (enabled && item != null && eventDate != null &&
                    !eventDate.isAfter(LocalDate.now()) &&
                    canPostWeeklyNotifications(appContext)
                ) {
                    showWeeklyReminderNotification(
                        appContext,
                        item,
                        eventDate
                    )
                }
                WeeklyReminderScheduler.refresh(
                    appContext,
                    items,
                    enabled,
                    ZonedDateTime.now()
                )
            } catch (error: Exception) {
                android.util.Log.w("WeeklyReminder", "Could not process scheduled weekly reminder", error)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

internal class WeeklyReminderRescheduleReceiver : AndroidBroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in setOf(
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_DATE_CHANGED
            )
        ) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val preferences = appContext.dataStore.data.first()
                val enabled = preferences[WEEKLY_REMINDERS_ENABLED] ?: false
                val items = parseWeeklyPlan(preferences[WEEKLY_PLAN_KEY] ?: "")
                WeeklyReminderScheduler.refresh(appContext, items, enabled)
            } catch (error: Exception) {
                android.util.Log.w("WeeklyReminder", "Could not restore weekly reminder schedule", error)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

private val WEEKLY_PLAN_KEY = androidx.datastore.preferences.core.stringPreferencesKey("weekly_plan")

private fun showWeeklyReminderNotification(
    context: Context,
    item: WeeklyPlanItem,
    occurrenceDate: LocalDate
) {
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        manager.createNotificationChannel(
            NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "یادآوری برنامه هفتگی",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "یادآوری رویدادهای ثبت‌شده در برنامه هفتگی"
            }
        )
    }

    val openAppIntent = Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    val contentIntent = PendingIntent.getActivity(
        context,
        REMINDER_REQUEST_CODE + 1,
        openAppIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    val message = "${item.title} · ساعت ${normalizeWeeklyPlanTime(item.time)}"
    val notification = Notification.Builder(context, NOTIFICATION_CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_popup_reminder)
        .setContentTitle("یادآوری آوا")
        .setContentText(message)
        .setStyle(Notification.BigTextStyle().bigText(message))
        .setContentIntent(contentIntent)
        .setAutoCancel(true)
        .setWhen(System.currentTimeMillis())
        .build()
    manager.notify(occurrenceDate.hashCode() and Int.MAX_VALUE, notification)
}
