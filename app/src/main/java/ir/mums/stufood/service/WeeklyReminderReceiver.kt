package ir.mums.stufood.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ir.mums.stufood.BananiteApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Handles: the weekly alarm, the "Skip next week" button, and re-arming after a reboot / app update
 * (alarms don't survive either).
 */
class WeeklyReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val prefs = BananiteApp.instance.userPrefs
                when (intent.action) {
                    WeeklyReminder.ACTION_FIRE -> {
                        if (prefs.weekReminderEnabled.first()) {
                            val now = System.currentTimeMillis()
                            val mutedUntil = prefs.weekReminderMutedUntil.first()

                            if (prefs.remindersSilenced(now)) {
                                // "Mute all" / "Mute reminders" is on.
                            } else if (mutedUntil > now) {
                                // Still muted: swallow this firing and keep the mute.
                            } else {
                                // Clear stale/expired mute, if any.
                                if (mutedUntil != 0L) {
                                    prefs.saveWeekReminderMutedUntil(0)
                                }

                                // Legacy one-week skip support.
                                if (prefs.weekReminderSkipNext.first()) {
                                    prefs.saveWeekReminderSkipNext(false)
                                } else {
                                    WeeklyReminder.show(app)
                                }
                            }
                        }
                    }

                    WeeklyReminder.ACTION_SKIP_NEXT -> {
                        // Notification button is now "Mute 1 week".
                        val mutedUntil = WeeklyReminder.muteUntilForWeeks(
                            weeks = 1,
                            day = prefs.weekReminderDay.first(),
                            hour = prefs.weekReminderHour.first(),
                            minute = prefs.weekReminderMinute.first()
                        )
                        prefs.saveWeekReminderMutedUntil(mutedUntil)
                        prefs.saveWeekReminderSkipNext(false)
                        WeeklyReminder.dismiss(app)
                    }

                    LowCreditReminder.ACTION_FIRE -> LowCreditReminder.check(app)

                    // BOOT_COMPLETED / MY_PACKAGE_REPLACED: nothing to do except re-arm below.
                }
                WeeklyReminder.reschedule(app)
                LowCreditReminder.reschedule(app)
            } finally {
                pending.finish()
            }
        }
    }
}
