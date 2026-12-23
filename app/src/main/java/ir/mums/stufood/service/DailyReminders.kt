package ir.mums.stufood.service

import android.app.AlarmManager
import android.app.Application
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
 * On top of those, the optional "reserve ahead" reminder rides on the NIGHT slot: at 21:00 it looks
 * two days ahead and, if that day has no reservation, says so (it is off by default and has its
 * own channel, its own switch and a "Don't show this" button that switches it off).
 *
 * One exact alarm per slot (see [ExactAlarms]) is pending while any reminder that uses the slot is on (or a
 * one-day "remind me tomorrow" override is waiting for it). The alarm carries its own trigger
 * time, so a firing that Doze delayed past midnight still knows which day it belongs to. The
 * content is decided when the alarm fires, from the history table.
 *
 * Two per-kind pieces of state live in [UserPrefs]:
 *  - mute: "muted until" epoch day (exclusive). A firing whose fire date is before it is swallowed.
 *  - remind-once: a one-day override that fires an on-the-day reminder exactly once, beating
 *    the off switch, any mute and the weekend exclusion for that date.
 * The settings screen and the notification buttons write the same values, so they stay in sync.
 */
object DailyReminders {

    const val CH_NIGHT = "night_reminder"
    const val CH_DAY = "day_reminder"
    const val CH_AHEAD = "reserve_ahead_reminder"

    const val ACTION_FIRE = "ir.mums.stufood.action.DAILY_REMINDER_FIRE"
    const val ACTION_MUTE = "ir.mums.stufood.action.DAILY_REMINDER_MUTE"
    const val ACTION_REMIND_ONCE = "ir.mums.stufood.action.DAILY_REMINDER_REMIND_ONCE"
    const val ACTION_DISABLE_AHEAD = "ir.mums.stufood.action.DAILY_REMINDER_DISABLE_AHEAD"
    const val EXTRA_SLOT = "slot"
    const val EXTRA_TRIGGER = "trigger_millis"
    const val EXTRA_KIND = "kind"

    /** The day a notification was *posted for*. Means the same thing for both notification buttons. */
    const val EXTRA_FIRE_DATE = "fire_epoch_day"

    // Notification ids / PendingIntent request codes: each block adds the kind's (or slot's) ordinal.
    private const val NOTIF_ID_BASE = 4300
    private const val REQ_ALARM_BASE = 4310
    private const val REQ_OPEN_BASE = 4320
    private const val REQ_MUTE_BASE = 4330
    private const val REQ_REMIND_BASE = 4340

    // The reserve-ahead reminder is not a DailyReminderKind, so it has fixed ids of its own.
    private const val NOTIF_ID_AHEAD = 4305
    private const val REQ_OPEN_AHEAD = 4350
    private const val REQ_DISABLE_AHEAD = 4351

    /** An alarm delivered later than this is useless ("lunch is at noon"), so it is dropped. */
    private const val MAX_LATE_MS = 3L * 60 * 60 * 1000

    private val TEHRAN: ZoneId = ZoneId.of("Asia/Tehran")

    /** Days that never count as "needs a buy-food reminder" while the weekend switch is on. */
    private val WEEKEND = setOf(DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)

    private val prefs: UserPrefs get() = BananiteApp.instance.userPrefs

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
        nm.createNotificationChannel(
            NotificationChannel(CH_AHEAD, "Reserve-ahead reminder", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Two days ahead, tells you which day you have not reserved food for yet"
            }
        )
    }

    // ------------------------------------------------------------------ settings lookups

    private fun UserPrefs.groupEnabled(kind: DailyReminderKind): Flow<Boolean> =
        if (kind.night) nightReminderEnabled else dayReminderEnabled

    private fun UserPrefs.typeEnabled(kind: DailyReminderKind): Flow<Boolean> = when (kind) {
        DailyReminderKind.NIGHT_BUY -> nightReminderBuy
        DailyReminderKind.NIGHT_RESERVED -> nightReminderReserved
        DailyReminderKind.DAY_BUY -> dayReminderBuy
        DailyReminderKind.DAY_RESERVED -> dayReminderReserved
    }

    /** Switched on in settings: the group switch AND the per-type switch. */
    private suspend fun UserPrefs.isOn(kind: DailyReminderKind): Boolean =
        groupEnabled(kind).first() && typeEnabled(kind).first()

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

    private suspend fun isMutedOn(p: UserPrefs, kind: DailyReminderKind, fireDate: LocalDate) =
        isMuted(p.dailyMutedUntil(kind).first(), fireDate)

    // ------------------------------------------------------------------ scheduling

    /**
     * Keeps the alarms in step with the settings. Everything [reschedule] reads is listed here, so
     * adding an input to one and forgetting the other (which is how a "remind once" change once
     * went unnoticed) cannot happen again.
     */
    fun watch(app: Application, scope: CoroutineScope, userPrefs: UserPrefs) {
        ensureChannels(app)
        scope.launch {
            val inputs = buildList<Flow<Any>> {
                add(userPrefs.nightReminderEnabled)
                add(userPrefs.nightReminderBuy)
                add(userPrefs.nightReminderReserved)
                add(userPrefs.dayReminderEnabled)
                add(userPrefs.dayReminderBuy)
                add(userPrefs.dayReminderReserved)
                add(userPrefs.aheadReminderEnabled)
                DailyReminderKind.DAY.forEach { add(userPrefs.dailyRemindOnce(it)) }
            }
            combine(inputs) { it.toList() }
                .distinctUntilChanged()
                .collect { reschedule(app) }
        }
    }

    fun nextTriggerMillis(slot: ReminderSlot, now: ZonedDateTime = now()): Long {
        var t = now.with(slot.time).withSecond(0).withNano(0)
        if (!t.isAfter(now)) t = t.plusDays(1)
        return t.toInstant().toEpochMilli()
    }

    /** Reads the saved switches (and one-day overrides) and arms or cancels the three alarms. */
    suspend fun reschedule(ctx: Context) {
        val p = prefs
        val now = now()
        val wanted = HashSet<ReminderSlot>()
        for (kind in DailyReminderKind.entries) {
            if (p.isOn(kind) || hasUpcomingOverride(p, kind, now)) wanted += kind.slot
        }
        if (p.aheadReminderEnabled.first()) wanted += ReminderSlot.NIGHT
        for (slot in ReminderSlot.entries) arm(ctx, slot, slot in wanted)
    }

    /** True while a one-day override for [kind] still has its firing ahead of it. */
    private suspend fun hasUpcomingOverride(p: UserPrefs, kind: DailyReminderKind, now: ZonedDateTime): Boolean {
        val day = p.dailyRemindOnce(kind).first()
        if (day <= 0) return false
        if (day < now.toLocalDate().toEpochDay()) {   // stale (its day is over): drop it
            p.saveDailyRemindOnce(kind, 0)
            return false
        }
        // A same-day override whose time has passed is NOT cleared here: the alarm that just
        // fired may not have consumed it yet. The firing (or tomorrow's tidy-up) removes it.
        return isOverrideUpcoming(kind, day, now)
    }

    /** True while a stored one-day override still has its firing ahead of it (also used by settings). */
    fun isOverrideUpcoming(kind: DailyReminderKind, epochDay: Long, now: ZonedDateTime = now()): Boolean =
        epochDay > 0 && fireMillis(kind, LocalDate.ofEpochDay(epochDay)) > now.toInstant().toEpochMilli()

    internal fun fireMillis(kind: DailyReminderKind, date: LocalDate): Long =
        date.atTime(kind.fireTime).atZone(TEHRAN).toInstant().toEpochMilli()

    private fun arm(ctx: Context, slot: ReminderSlot, on: Boolean) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val trigger = nextTriggerMillis(slot)
        val pi = alarmIntent(ctx, slot, trigger)
        if (on) ExactAlarms.set(ctx, trigger, pi) else am.cancel(pi)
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
        val p = prefs
        val fireDate = Instant.ofEpochMilli(triggerMillis).atZone(TEHRAN).toLocalDate()
        clearExpiredMutes(p, fireDate)
        clearExpiredOverrides(p, fireDate)
        // "Mute all" and "Mute reminders" beat everything, including a one-day override.
        if (p.remindersSilenced(triggerMillis)) return
        when (slot) {
            ReminderSlot.NIGHT -> {
                fireNight(ctx, p, fireDate)
                fireAhead(ctx, p, fireDate)
            }
            ReminderSlot.MORNING -> fireDaySlot(ctx, p, fireDate, DailyReminderKind.DAY_BUY)
            ReminderSlot.NOON -> fireDaySlot(ctx, p, fireDate, DailyReminderKind.DAY_RESERVED)
        }
    }

    private suspend fun fireNight(ctx: Context, p: UserPrefs, fireDate: LocalDate) {
        val buy = DailyReminderKind.NIGHT_BUY.takeIf { p.isOn(it) && !isMutedOn(p, it, fireDate) }
        val reserved = DailyReminderKind.NIGHT_RESERVED.takeIf { p.isOn(it) && !isMutedOn(p, it, fireDate) }
        deliver(ctx, p, fireDate, target = fireDate.plusDays(1), buy = buy, reserved = reserved)
    }

    /**
     * "Reserve ahead": at the night slot, looks at the day after tomorrow ([fireDate] + 2; a
     * Saturday night is about Monday). It only speaks up when that day has no reservation at all,
     * and it follows the "Exclude weekends" switch, so Thursday and Friday are never nagged about.
     */
    private suspend fun fireAhead(ctx: Context, p: UserPrefs, fireDate: LocalDate) {
        if (!p.aheadReminderEnabled.first()) return
        val target = fireDate.plusDays(2)
        if (weekendSkipped(p, target, bypass = false)) return
        if (BananiteApp.instance.foodHistory.reminderStatus(target) is ReminderDayStatus.NotReserved) {
            showAhead(ctx, target)
        }
    }

    private suspend fun fireDaySlot(ctx: Context, p: UserPrefs, fireDate: LocalDate, kind: DailyReminderKind) {
        val once = p.dailyRemindOnce(kind).first() == fireDate.toEpochDay()
        // One-shot: consumed before anything is posted, whatever the status turns out to be, so it
        // can never wipe the next day's override set from this notification's button.
        if (once) p.saveDailyRemindOnce(kind, 0)
        // A one-day override wins over the off switch AND any mute, for exactly this fire date.
        if (once || (p.isOn(kind) && !isMutedOn(p, kind, fireDate))) {
            deliver(
                ctx, p, fireDate, target = fireDate,
                buy = kind.takeIf { it.buy }, reserved = kind.takeIf { !it.buy },
                bypassWeekend = once
            )
        }
    }

    private suspend fun deliver(
        ctx: Context, p: UserPrefs, fireDate: LocalDate, target: LocalDate,
        buy: DailyReminderKind?, reserved: DailyReminderKind?, bypassWeekend: Boolean = false
    ) {
        if (buy == null && reserved == null) return
        when (val status = BananiteApp.instance.foodHistory.reminderStatus(target)) {
            is ReminderDayStatus.Reserved -> if (reserved != null) {
                show(ctx, reserved, fireDate, target, status.meals, followUp(p, reserved, fireDate))
            }
            ReminderDayStatus.NotReserved -> if (buy != null && !weekendSkipped(p, target, bypassWeekend)) {
                show(ctx, buy, fireDate, target, emptyList(), followUp(p, buy, fireDate))
            }
            ReminderDayStatus.NothingPending, ReminderDayStatus.NoData -> Unit
        }
    }

    private suspend fun weekendSkipped(p: UserPrefs, target: LocalDate, bypass: Boolean): Boolean =
        !bypass && p.excludeWeekend.first() && target.dayOfWeek in WEEKEND

    /** The second button of a reminder, next to "Open app". */
    private enum class FollowUp { MUTE, REMIND, NONE }

    /**
     * Depends on whether the on-the-day reminder of this type will fire tomorrow (tomorrow as
     * seen from [fireDate]), either because it is switched on or through a pending override:
     *  - it will                            -> "Don't remind tomorrow"
     *  - it won't                           -> "Remind me tomorrow"
     *  - buy food, and tomorrow is an excluded weekend day -> no button, there is nothing to offer
     */
    private suspend fun followUp(p: UserPrefs, kind: DailyReminderKind, fireDate: LocalDate): FollowUp {
        val day = kind.dailyTwin ?: kind   // night kinds look at their twin, day kinds at themselves
        val tomorrow = fireDate.plusDays(1)
        if (p.dailyRemindOnce(day).first() == tomorrow.toEpochDay()) return FollowUp.MUTE
        if (day.buy && weekendSkipped(p, tomorrow, bypass = false)) return FollowUp.NONE
        return if (p.isOn(day) && !isMutedOn(p, day, tomorrow)) FollowUp.MUTE else FollowUp.REMIND
    }

    /** Drops mutes that no longer cover any future firing, so the settings screen stays tidy. */
    private suspend fun clearExpiredMutes(p: UserPrefs, fireDate: LocalDate) {
        for (kind in DailyReminderKind.entries) {
            val until = p.dailyMutedUntil(kind).first()
            if (until > 0 && until <= fireDate.toEpochDay()) p.saveDailyMutedUntil(listOf(kind), 0)
        }
    }

    /** Drops overrides whose day has already passed (the firing slot consumes its own). */
    private suspend fun clearExpiredOverrides(p: UserPrefs, fireDate: LocalDate) {
        for (kind in DailyReminderKind.entries) {
            val day = p.dailyRemindOnce(kind).first()
            if (day in 1 until fireDate.toEpochDay()) p.saveDailyRemindOnce(kind, 0)
        }
    }

    // ------------------------------------------------------------------ the notification buttons

    /**
     * "Don't remind tomorrow".
     *  - Night notification: silences tomorrow's night reminder of the same type AND the
     *    on-the-day reminder of the same type that corresponds to it (buy <-> buy, go-to-self <-> go-to-self).
     *  - On-the-day notification: silences only that reminder, for the next day.
     * [fireDate] is the day the notification was posted for, so pressing it after midnight
     * still means the right "tomorrow". An explicit "don't" also cancels a pending "remind me".
     */
    suspend fun handleMute(ctx: Context, kind: DailyReminderKind, fireDate: LocalDate) {
        val p = prefs
        val kinds = listOfNotNull(kind, kind.dailyTwin)
        // Fire dates before (fireDate + 2) are muted: that covers fireDate + 1, "tomorrow".
        p.saveDailyMutedUntil(kinds, fireDate.toEpochDay() + 2, onlyExtend = true)
        kinds.forEach { p.saveDailyRemindOnce(it, 0) }
        dismiss(ctx, kind)
    }

    /**
     * "Remind me tomorrow": fires the on-the-day reminder once, tomorrow, ignoring the off switch
     * for that day. From a night notification that is its on-the-day twin; from an on-the-day
     * notification it is the same reminder again. [fireDate] is the notification's fire date,
     * exactly as for [handleMute]. The receiver re-arms afterwards, which is what sets the slot's
     * alarm even though the setting is off.
     */
    suspend fun handleRemindOnce(ctx: Context, kind: DailyReminderKind, fireDate: LocalDate) {
        val twin = kind.dailyTwin ?: kind
        val target = fireDate.plusDays(1)
        // Pressed after the twin's time on the target day: there is nothing left to remind about,
        // and storing it would only leave a stale "will fire today" line in settings.
        if (fireMillis(twin, target) > System.currentTimeMillis()) {
            prefs.saveDailyRemindOnce(twin, target.toEpochDay())
        }
        dismiss(ctx, kind)
    }

    private fun dismiss(ctx: Context, kind: DailyReminderKind) {
        ctx.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID_BASE + kind.ordinal)
    }

    /**
     * "Don't show this" on the reserve-ahead notification: switches the setting off (the settings
     * screen reads the same value) and removes the notification. The receiver re-arms afterwards,
     * which cancels the night alarm if nothing else needs it.
     */
    suspend fun handleDisableAhead(ctx: Context) {
        prefs.saveAheadReminderEnabled(false)
        ctx.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID_AHEAD)
    }

    // ------------------------------------------------------------------ notifications

    private fun show(
        ctx: Context, kind: DailyReminderKind, fireDate: LocalDate, target: LocalDate,
        meals: List<ReservedMeal>, followUp: FollowUp
    ) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return
        ensureChannels(ctx)

        val label = dayLabel(target)
        val list = meals.joinToString("\n") { mealLine(it) }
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
        // Collapsed view: for reserved food show the food itself, not just the date line.
        val collapsed = if (meals.isNotEmpty()) meals.joinToString(" • ") { it.foodName }
        else text.lineSequence().firstOrNull { it.isNotBlank() } ?: text

        val builder = NotificationCompat.Builder(ctx, if (kind.night) CH_NIGHT else CH_DAY)
            .setSmallIcon(R.drawable.ic_stat_bananite)
            .setContentTitle(title)
            .setContentText(collapsed)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)

        openAppIntent(ctx, REQ_OPEN_BASE + kind.ordinal)?.let { launch ->
            builder.setContentIntent(launch).addAction(0, "Open app", launch)
        }
        when (followUp) {
            FollowUp.REMIND ->
                builder.addAction(0, "Remind me tomorrow", buttonIntent(ctx, kind, fireDate, ACTION_REMIND_ONCE, REQ_REMIND_BASE))
            FollowUp.MUTE ->
                builder.addAction(0, "Don't remind tomorrow", buttonIntent(ctx, kind, fireDate, ACTION_MUTE, REQ_MUTE_BASE))
            FollowUp.NONE -> Unit
        }
        nm.notify(NOTIF_ID_BASE + kind.ordinal, builder.build())
    }

    /** The reserve-ahead notification: names the unreserved day by weekday and Jalali date. */
    private fun showAhead(ctx: Context, target: LocalDate) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return
        ensureChannels(ctx)

        val label = dayLabel(target)
        val text = "You haven't reserved food for $label yet. Remember to reserve it."
        val builder = NotificationCompat.Builder(ctx, CH_AHEAD)
            .setSmallIcon(R.drawable.ic_stat_bananite)
            .setContentTitle("No food reserved for $label")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)

        openAppIntent(ctx, REQ_OPEN_AHEAD)?.let { launch ->
            builder.setContentIntent(launch).addAction(0, "Open app", launch)
        }
        val disable = PendingIntent.getBroadcast(
            ctx, REQ_DISABLE_AHEAD,
            Intent(ctx, DailyReminderReceiver::class.java).setAction(ACTION_DISABLE_AHEAD),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        builder.addAction(0, "Don't show this", disable)
        // One notification: tonight's replaces last night's if it is still there.
        nm.notify(NOTIF_ID_AHEAD, builder.build())
    }

    private fun mealLine(m: ReservedMeal): String = buildString {
        if (m.mealName.isNotBlank()) append(m.mealName).append(": ")
        append(m.foodName)
        m.selfName?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
    }

    private fun buttonIntent(ctx: Context, kind: DailyReminderKind, fireDate: LocalDate, action: String, requestBase: Int): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, requestBase + kind.ordinal,
            Intent(ctx, DailyReminderReceiver::class.java).setAction(action)
                .putExtra(EXTRA_KIND, kind.id)
                .putExtra(EXTRA_FIRE_DATE, fireDate.toEpochDay()),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun dayLabel(d: LocalDate): String {
        val j = JalaliCalendar.gregorianToJalali(d.year, d.monthValue, d.dayOfMonth)
        return "${JalaliCalendar.weekdayName(j.year, j.month, j.day)} ${j.format()}"
    }

    private fun openAppIntent(ctx: Context, requestCode: Int): PendingIntent? {
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        } ?: return null
        return PendingIntent.getActivity(
            ctx, requestCode, launch,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}
