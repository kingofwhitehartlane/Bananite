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
                            if (prefs.weekReminderSkipNext.first()) {
                                prefs.saveWeekReminderSkipNext(false) // swallow this one, the next shows normally
                            } else {
                                WeeklyReminder.show(app)
                            }
                        }
                    }
                    WeeklyReminder.ACTION_SKIP_NEXT -> {
                        prefs.saveWeekReminderSkipNext(true)
                        WeeklyReminder.dismiss(app)
                    }
                    // BOOT_COMPLETED / MY_PACKAGE_REPLACED: nothing to do except re-arm below.
                }
                WeeklyReminder.reschedule(app)
            } finally {
                pending.finish()
            }
        }
    }
}