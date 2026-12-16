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
import ir.mums.stufood.data.DailyReminderKind
import ir.mums.stufood.data.ReminderSlot
import ir.mums.stufood.data.UserPrefs
import ir.mums.stufood.data.history.ReminderDayStatus
import ir.mums.stufood.data.history.ReservedMeal
import ir.mums.stufood.util.JalaliCalendar
import kotlinx.coroutines.flow.first
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Night-before and on-the-day food reminders, driven by the local food history.
 *
 *  - NIGHT   21:00  about tomorrow: reserved -> "go to the self"; not reserved -> "buy food".
 *  - MORNING 08:00  about today:    not reserved -> "buy food".
 *  - NOON    12:00  about today:    reserved -> "go to the self".
 *
 * One inexact alarm per slot is always pending (same approach as [WeeklyReminder]). The alarm
 * carries its own trigger time, so a firing that Doze delayed past midnight still knows which
 * day it belongs to. The content is decided when the alarm fires, from the history table.
 *
 * Mutes are "muted until" epoch days per [DailyReminderKind]: a reminder whose fire date is
 * before that day is swallowed. The settings screen and the notification buttons both write
 * the same values, so they are always in sync.
 */
object DailyReminders {

    const val CH_NIGHT = "night_reminder"
    const val CH_DAY = "day_reminder"

    const val ACTION_FIRE = "ir.mums.stufood.action.DAILY_REMINDER_FIRE"
    const val ACTION_MUTE = "ir.mums.stufood.action.DAILY_REMINDER_MUTE"
    const val EXTRA_SLOT = "slot"
    const val EXTRA_TRIGGER = "trigger_millis"
    const val EXTRA_KIND = "kind"
    const val EXTRA_FIRE_DATE = "fire_epoch_day"

    const val ACTION_REMIND_ONCE = "ir.mums.stufood.action.DAILY_REMINDER_REMIND_ONCE"
    private const val REQ_REMIND_BASE = 4340  // + DailyReminderKind.ordinal

    private const val NOTIF_ID_BASE = 4300   // + DailyReminderKind.ordinal
    private const val REQ_ALARM_BASE = 4310  // + ReminderSlot.ordinal
    private const val REQ_OPEN_BASE = 4320   // + DailyReminderKind.ordinal
    private const val REQ_MUTE_BASE = 4330   // + DailyReminderKind.ordinal

    /** An alarm delivered later than this is useless ("lunch is at noon"), so it is dropped. */
    private const val MAX_LATE_MS = 3L * 60 * 60 * 1000

    private val TEHRAN: ZoneId = ZoneId.of("Asia/Tehran")

    /** Days that never count as "needs a buy-food reminder" while the weekend switch is on. */
    private val WEEKEND = setOf(DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)

    fun now(): ZonedDateTime = ZonedDateTime.now(TEHRAN)

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_NIGHT, "Night-before food reminder", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Tells you the evening before whether tomorrow's food is reserved"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_DAY, "Daily food reminder", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Reminds you on the day to buy food or to go to the self"
            }
        )
    }

    // ------------------------------------------------------------------ mute maths

    /** First fire date of [kind] that has not happened yet (today until its time has passed). */
    fun firstPendingDate(kind: DailyReminderKind, now: ZonedDateTime = now()): LocalDate {
        val today = now.toLocalDate()
        return if (now.toLocalTime().isBefore(kind.fireTime)) today else today.plusDays(1)
    }

    /** "Muted until" for a manual mute of [days] days starting with the next pending firing. */
    fun muteUntilEpochDay(kind: DailyReminderKind, days: Int, now: ZonedDateTime = now()): Long =
        if (days <= 0) 0L else firstPendingDate(kind, now).toEpochDay() + days

    /** Days of mute still ahead, as shown in settings. 0 = not muted. */
    fun daysLeft(kind: DailyReminderKind, untilEpochDay: Long, now: ZonedDateTime = now()): Int =
        if (untilEpochDay <= 0) 0
        else (untilEpochDay - firstPendingDate(kind, now).toEpochDay()).toInt().coerceAtLeast(0)

    private fun isMuted(untilEpochDay: Long, fireDate: LocalDate) = fireDate.toEpochDay() < untilEpochDay

    // ------------------------------------------------------------------ scheduling

    fun nextTriggerMillis(slot: ReminderSlot, now: ZonedDateTime = now()): Long {
        var t = now.with(slot.time).withSecond(0).withNano(0)
        if (!t.isAfter(now)) t = t.plusDays(1)
        return t.toInstant().toEpochMilli()
    }

    /** Reads the saved switches (and one-day overrides) and (re)arms or cancels the three alarms. */
    suspend fun reschedule(ctx: Context) {
        val p = BananiteApp.instance.userPrefs
        val night = p.nightReminderEnabled.first() && (p.nightReminderBuy.first() || p.nightReminderReserved.first())
        val dayOn = p.dayReminderEnabled.first()
        val now = now()
        val nowMs = now.toInstant().toEpochMilli()
        // A "Remind me tomorrow" override arms its slot even while the setting is off.
        suspend fun onceAhead(kind: DailyReminderKind): Boolean {
            val d = p.dailyRemindOnce(kind).first()
            if (d <= 0) return false
            if (d < now.toLocalDate().toEpochDay()) {   // stale (its day passed): drop it
                p.saveDailyRemindOnce(kind, 0)
                return false
            }
            val fireMs = LocalDate.ofEpochDay(d).atTime(kind.fireTime).atZone(TEHRAN).toInstant().toEpochMilli()
            return fireMs > nowMs
        }
        apply(
            ctx,
            night = night,
            morning = (dayOn && p.dayReminderBuy.first()) || onceAhead(DailyReminderKind.DAY_BUY),
            noon = (dayOn && p.dayReminderReserved.first()) || onceAhead(DailyReminderKind.DAY_RESERVED)
        )
    }

    private fun apply(ctx: Context, night: Boolean, morning: Boolean, noon: Boolean) {
        arm(ctx, ReminderSlot.NIGHT, night)
        arm(ctx, ReminderSlot.MORNING, morning)
        arm(ctx, ReminderSlot.NOON, noon)
    }

    private fun arm(ctx: Context, slot: ReminderSlot, on: Boolean) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val trigger = nextTriggerMillis(slot)
        val pi = alarmIntent(ctx, slot, trigger)
        if (on) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi) else am.cancel(pi)
    }

    private fun alarmIntent(ctx: Context, slot: ReminderSlot, trigger: Long): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, REQ_ALARM_BASE + slot.ordinal,
            Intent(ctx, DailyReminderReceiver::class.java).setAction(ACTION_FIRE)
                .putExtra(EXTRA_SLOT, slot.name)
                .putExtra(EXTRA_TRIGGER, trigger),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    // ------------------------------------------------------------------ firing

    suspend fun handleFire(ctx: Context, slot: ReminderSlot, triggerMillis: Long) {
        if (System.currentTimeMillis() - triggerMillis > MAX_LATE_MS) return
        val p = BananiteApp.instance.userPrefs
        val fireDate = Instant.ofEpochMilli(triggerMillis).atZone(TEHRAN).toLocalDate()
        clearExpiredMutes(p, fireDate)
        clearExpiredOverrides(p, fireDate)
        // A one-day override wins over the off switch AND any mute, for exactly this fire date.
        suspend fun once(kind: DailyReminderKind): Boolean =
            p.dailyRemindOnce(kind).first() == fireDate.toEpochDay()
        suspend fun wanted(kind: DailyReminderKind, on: Boolean, remindOnce: Boolean = false): DailyReminderKind? =
            kind.takeIf { (on || remindOnce) && (remindOnce || !isMuted(p.dailyMutedUntil(kind).first(), fireDate)) }
        when (slot) {
            ReminderSlot.NIGHT -> if (p.nightReminderEnabled.first()) {
                deliver(
                    ctx, p, fireDate, target = fireDate.plusDays(1),
                    buy = wanted(DailyReminderKind.NIGHT_BUY, p.nightReminderBuy.first()),
                    reserved = wanted(DailyReminderKind.NIGHT_RESERVED, p.nightReminderReserved.first())
                )
            }
            ReminderSlot.MORNING -> {
                val o = once(DailyReminderKind.DAY_BUY)
                if (p.dayReminderEnabled.first() || o) {
                    deliver(ctx, p, fireDate, fireDate,
                        buy = wanted(DailyReminderKind.DAY_BUY, p.dayReminderBuy.first(), o),
                        reserved = null, bypassWeekend = o)
                }
                if (o) p.saveDailyRemindOnce(DailyReminderKind.DAY_BUY, 0)   // one-shot: consumed
            }
            ReminderSlot.NOON -> {
                val o = once(DailyReminderKind.DAY_RESERVED)
                if (p.dayReminderEnabled.first() || o) {
                    deliver(ctx, p, fireDate, fireDate, buy = null,
                        reserved = wanted(DailyReminderKind.DAY_RESERVED, p.dayReminderReserved.first(), o))
                }
                if (o) p.saveDailyRemindOnce(DailyReminderKind.DAY_RESERVED, 0)
            }
        }
    }

    private suspend fun deliver(
        ctx: Context, p: UserPrefs, fireDate: LocalDate, target: LocalDate,
        buy: DailyReminderKind?, reserved: DailyReminderKind?, bypassWeekend: Boolean = false
    ) {
        if (buy == null && reserved == null) return
        when (val status = BananiteApp.instance.foodHistory.reminderStatus(target)) {
            is ReminderDayStatus.Reserved -> if (reserved != null)
                show(ctx, reserved, fireDate, target, status.meals, remindInstead = dailyTwinOff(p, reserved))
            ReminderDayStatus.NotReserved -> if (buy != null) {
                val skipped = !bypassWeekend && p.excludeWeekend.first() && target.dayOfWeek in WEEKEND
                if (!skipped) show(ctx, buy, fireDate, target, emptyList(), remindInstead = dailyTwinOff(p, buy))
            }
            ReminderDayStatus.NothingPending, ReminderDayStatus.NoData -> Unit
        }
    }

    /** True when the on-the-day twin of a night kind won't fire tomorrow because its setting is off. */
    private suspend fun dailyTwinOff(p: UserPrefs, kind: DailyReminderKind): Boolean {
        val twin = kind.dailyTwin ?: return false   // day kinds keep the mute button
        val perType = if (twin.buy) p.dayReminderBuy.first() else p.dayReminderReserved.first()
        return !(p.dayReminderEnabled.first() && perType)
    }

    /** Drops overrides whose day has already passed (the firing slot consumes its own). */
    private suspend fun clearExpiredOverrides(p: UserPrefs, fireDate: LocalDate) {
        for (kind in DailyReminderKind.entries) {
            val d = p.dailyRemindOnce(kind).first()
            if (d in 1 until fireDate.toEpochDay()) p.saveDailyRemindOnce(kind, 0)
        }
    }

    /** Drops mutes that no longer cover any future firing, so the settings screen stays tidy. */
    private suspend fun clearExpiredMutes(p: UserPrefs, fireDate: LocalDate) {
        for (kind in DailyReminderKind.entries) {
            val until = p.dailyMutedUntil(kind).first()
            if (until > 0 && until <= fireDate.toEpochDay()) p.saveDailyMutedUntil(listOf(kind), 0)
        }
    }

    // ------------------------------------------------------------------ the notification buttons

    /**
     * "Don't remind tomorrow".
     *  - Night notification: silences tomorrow's night reminder of the same type AND the
     *    on-the-day reminder of the same type that corresponds to it (buy <-> buy, go-to-self <-> go-to-self).
     *  - On-the-day notification: silences only that reminder, for the next day.
     * [fireDate] is the day the notification was posted for, so pressing it after midnight
     * still means the right "tomorrow".
     */
    suspend fun handleMute(ctx: Context, kind: DailyReminderKind, fireDate: LocalDate) {
        val p = BananiteApp.instance.userPrefs
        val kinds = listOfNotNull(kind, kind.dailyTwin)
        p.saveDailyMutedUntil(kinds, fireDate.toEpochDay() + 2, onlyExtend = true)
        kinds.forEach { p.saveDailyRemindOnce(it, 0) }   // an explicit "don't" cancels a pending "remind"
        ctx.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID_BASE + kind.ordinal)
    }

    /**
    * "Remind me tomorrow" on a night notification whose daily twin is switched off:
    * fires that twin once on [fireDate] (tomorrow), ignoring the off setting for that day.
    * The receiver re-arms the alarms afterwards, so the slot's alarm is set even though
    * the setting is off.
    */
    suspend fun handleRemindOnce(ctx: Context, kind: DailyReminderKind, fireDate: LocalDate) {
        val twin = kind.dailyTwin ?: return
        BananiteApp.instance.userPrefs.saveDailyRemindOnce(twin, fireDate.toEpochDay())
        ctx.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID_BASE + kind.ordinal)
    }

    // ------------------------------------------------------------------ notifications

    private fun show(
        ctx: Context, kind: DailyReminderKind, fireDate: LocalDate, target: LocalDate,
        meals: List<ReservedMeal>, remindInstead: Boolean = false
    ) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return
        ensureChannels(ctx)

        val label = dayLabel(target)
        val list = meals.joinToString("\n") { m ->
            buildString {
                if (m.mealName.isNotBlank()) append(m.mealName).append(": ")
                append(m.foodName)
                m.selfName?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
            }
        }
        val (title, text) = when (kind) {
            DailyReminderKind.NIGHT_RESERVED ->
                "Tomorrow's food" to "$label\n$list\nDon't forget to go to the self."
            DailyReminderKind.NIGHT_BUY ->
                "No food reserved for tomorrow" to "Nothing is reserved for $label. Remember to buy food."
            DailyReminderKind.DAY_RESERVED ->
                "Time to go to the self" to "Today you have:\n$list"
            DailyReminderKind.DAY_BUY ->
                "No food reserved today" to "Nothing is reserved for today. Remember to buy food."
        }

        val open = openAppIntent(ctx, kind)
        val mute = PendingIntent.getBroadcast(
            ctx, REQ_MUTE_BASE + kind.ordinal,
            Intent(ctx, DailyReminderReceiver::class.java).setAction(ACTION_MUTE)
                .putExtra(EXTRA_KIND, kind.id)
                .putExtra(EXTRA_FIRE_DATE, fireDate.toEpochDay()),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        // Night notification whose daily twin is off: offer a one-day override instead of a mute.
        // EXTRA_FIRE_DATE carries the *target* day — the day the daily twin would fire.
        val remindOnce = if (remindInstead) PendingIntent.getBroadcast(
            ctx, REQ_REMIND_BASE + kind.ordinal,
            Intent(ctx, DailyReminderReceiver::class.java).setAction(ACTION_REMIND_ONCE)
                .putExtra(EXTRA_KIND, kind.id)
                .putExtra(EXTRA_FIRE_DATE, target.toEpochDay()),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        ) else null
        val n = NotificationCompat.Builder(ctx, if (kind.night) CH_NIGHT else CH_DAY)
            .setSmallIcon(if (kind.buy) R.drawable.ic_stat_cart else R.drawable.ic_stat_check)
            .setContentTitle(title)
            .setContentText(text.lineSequence().firstOrNull { it.isNotBlank() } ?: text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(0, "Open app", open)
            .addAction(
                0,
                if (remindInstead) "Remind me tomorrow" else "Don't remind tomorrow",
                remindOnce ?: mute
            )
            .build()
        nm.notify(NOTIF_ID_BASE + kind.ordinal, n)
    }

    private fun dayLabel(d: LocalDate): String {
        val j = JalaliCalendar.gregorianToJalali(d.year, d.monthValue, d.dayOfMonth)
        return "${JalaliCalendar.weekdayName(j.year, j.month, j.day)} ${j.format()}"
    }

    private fun openAppIntent(ctx: Context, kind: DailyReminderKind): PendingIntent? {
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        } ?: return null
        return PendingIntent.getActivity(
            ctx, REQ_OPEN_BASE + kind.ordinal, launch,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}
