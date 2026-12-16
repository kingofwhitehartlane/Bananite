package ir.mums.stufood.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ir.mums.stufood.data.DailyReminderKind
import ir.mums.stufood.data.ReminderSlot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Handles the daily reminder alarms, the "Don't remind tomorrow" buttons, and re-arming after
 * a reboot / app update. Every path ends by re-arming, so the next alarm is always pending.
 */
class DailyReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                when (intent.action) {
                    DailyReminders.ACTION_FIRE -> {
                        val slot = ReminderSlot.entries.firstOrNull { it.name == intent.getStringExtra(DailyReminders.EXTRA_SLOT) }
                        if (slot != null) {
                            DailyReminders.handleFire(
                                app, slot,
                                intent.getLongExtra(DailyReminders.EXTRA_TRIGGER, System.currentTimeMillis())
                            )
                        }
                    }
                    DailyReminders.ACTION_MUTE -> {
                        val kind = DailyReminderKind.fromId(intent.getStringExtra(DailyReminders.EXTRA_KIND))
                        val day = intent.getLongExtra(DailyReminders.EXTRA_FIRE_DATE, Long.MIN_VALUE)
                        if (kind != null && day != Long.MIN_VALUE) {
                            DailyReminders.handleMute(app, kind, LocalDate.ofEpochDay(day))
                        }
                    }
                    DailyReminders.ACTION_REMIND_ONCE -> {
                        val kind = DailyReminderKind.fromId(intent.getStringExtra(DailyReminders.EXTRA_KIND))
                        val day = intent.getLongExtra(DailyReminders.EXTRA_FIRE_DATE, Long.MIN_VALUE)
                        if (kind != null && day != Long.MIN_VALUE) {
                            DailyReminders.handleRemindOnce(app, kind, LocalDate.ofEpochDay(day))
                        }
                    }
                    // BOOT_COMPLETED / MY_PACKAGE_REPLACED: just re-arm below.
                }
                DailyReminders.reschedule(app)
            } finally {
                pending.finish()
            }
        }
    }
}
