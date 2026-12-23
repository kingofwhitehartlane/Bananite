package ir.mums.stufood.service

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import ir.mums.stufood.BananiteApp
import ir.mums.stufood.R
import kotlinx.coroutines.flow.first
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.Instant
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/**
 * Weekly "reserve the whole week" reminder.
 *
 * One alarm is always pending: the next time the chosen weekday + time comes around (Tehran time,
 * like the rest of the app). When it fires, [WeeklyReminderReceiver] posts the notification and
 * schedules the following week. "Skip next week" sets a flag that makes the receiver swallow
 * exactly one firing, so the next visible reminder is two weeks after the last one.
 *
 * Uses an exact-while-idle alarm (see [ExactAlarms]) so it fires on time. If exact alarms are
 * not allowed it falls back to an inexact one, which may be minutes late in Doze.
 */
object WeeklyReminder {

    const val CH_WEEK = "week_reminder"
    const val NOTIF_ID = 4201

    const val ACTION_FIRE = "ir.mums.stufood.action.WEEK_REMINDER_FIRE"
    const val ACTION_SKIP_NEXT = "ir.mums.stufood.action.WEEK_REMINDER_SKIP_NEXT"

    private const val REQ_ALARM = 4210
    private const val REQ_OPEN = 4211
    private const val REQ_SKIP = 4212

    private val TEHRAN: ZoneId = ZoneId.of("Asia/Tehran")

    /** Index 0 = Saturday .. 6 = Friday, the same order as JalaliCalendar.weekdayNames. */
    private val WEEK = listOf(
        DayOfWeek.SATURDAY, DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY,
        DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY
    )

    fun ensureChannel(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CH_WEEK, "Weekly reservation reminder", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "A weekly reminder to reserve food for the whole week"
            }
        )
    }

    /** Next moment (epoch ms) that is strictly after [now] and falls on [day] at [hour]:[minute]. */
    fun nextTriggerMillis(
        day: Int, hour: Int, minute: Int,
        now: ZonedDateTime = ZonedDateTime.now(TEHRAN)
    ): Long {
        var t = now
            .with(TemporalAdjusters.nextOrSame(WEEK[day.coerceIn(0, 6)]))
            .withHour(hour.coerceIn(0, 23)).withMinute(minute.coerceIn(0, 59))
            .withSecond(0).withNano(0)
        if (!t.isAfter(now)) t = t.plusWeeks(1)
        return t.toInstant().toEpochMilli()
    }

    /** Reads the saved settings and (re)sets or cancels the alarm accordingly. */
    suspend fun reschedule(ctx: Context) {
        val p = BananiteApp.instance.userPrefs
        apply(ctx, p.weekReminderEnabled.first(), p.weekReminderDay.first(), p.weekReminderHour.first(), p.weekReminderMinute.first())
    }

    fun apply(ctx: Context, enabled: Boolean, day: Int, hour: Int, minute: Int) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = alarmIntent(ctx)
        if (!enabled) {
            am.cancel(pi)
            return
        }
        // Same PendingIntent -> this replaces any alarm set earlier.
        ExactAlarms.set(ctx, nextTriggerMillis(day, hour, minute), pi)
    }

    fun show(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return
        ensureChannel(ctx)

        val open = openAppIntent(ctx)
        val skip = PendingIntent.getBroadcast(
            ctx, REQ_SKIP,
            Intent(ctx, WeeklyReminderReceiver::class.java).setAction(ACTION_SKIP_NEXT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(ctx, CH_WEEK)
            .setSmallIcon(R.drawable.ic_stat_bananite)
            .setContentTitle("Reserve your week")
            .setContentText("Don't forget to reserve food for the whole week.")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Don't forget to reserve food for the whole week."))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(0, "Open app", open)
            .addAction(0, "Mute 1 week", skip)
            .build()
        nm.notify(NOTIF_ID, n)
    }

    fun dismiss(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
    }

    private fun alarmIntent(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, REQ_ALARM,
            Intent(ctx, WeeklyReminderReceiver::class.java).setAction(ACTION_FIRE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun openAppIntent(ctx: Context): PendingIntent? {
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        } ?: return null
        return PendingIntent.getActivity(ctx, REQ_OPEN, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /**
    * Mutes the next [weeks] scheduled reminders starting from [now].
    *
    * Adds a 2-hour buffer after the last skipped slot so an inexact alarm delayed
    * by Doze is still reliably swallowed, without ever overlapping the week after.
    */
    fun muteUntilForWeeks(
        weeks: Int,
        day: Int,
        hour: Int,
        minute: Int,
        now: ZonedDateTime = ZonedDateTime.now(TEHRAN)
    ): Long {
        if (weeks <= 0) return 0L
        val firstSkipped = ZonedDateTime.ofInstant(
            Instant.ofEpochMilli(nextTriggerMillis(day, hour, minute, now)),
            TEHRAN
        )
        val lastSkipped = firstSkipped.plusWeeks((weeks - 1).toLong())
        return lastSkipped.plusHours(2).toInstant().toEpochMilli()
    }

    /** Next reminder strictly after [fromMillis]. */
    fun nextTriggerMillis(day: Int, hour: Int, minute: Int, fromMillis: Long): Long =
        nextTriggerMillis(
            day = day,
            hour = hour,
            minute = minute,
            now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(fromMillis), TEHRAN)
        )

}