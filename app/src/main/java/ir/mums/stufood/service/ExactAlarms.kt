package ir.mums.stufood.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build

/**
 * One place that decides how a reminder alarm is set.
 *
 * Exact (while-idle) alarms fire on the minute instead of being batched by the system, which is
 * what made reminders arrive ~30 minutes late. USE_EXACT_ALARM (API 33+) is granted automatically;
 * on Android 12/12L the SCHEDULE_EXACT_ALARM permission applies. If exact alarms are not allowed
 * for any reason, this falls back to the old inexact alarm so a reminder is never lost.
 */
object ExactAlarms {

    fun set(ctx: Context, triggerAtMillis: Long, pi: PendingIntent) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (allowed) {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
                return
            } catch (_: SecurityException) {
                // Permission was revoked between the check and the call: fall through.
            }
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
    }
}
