package ir.mums.stufood.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import ir.mums.stufood.data.DailyReminderKind
import ir.mums.stufood.data.ReminderSlot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate

/**
 * Handles the daily reminder alarms, the notification buttons ("Don't remind tomorrow" /
 * "Remind me tomorrow" / the reserve-ahead reminder's "Don't show this"), and re-arming after a reboot / app update.
 *
 * Every path ends by re-arming, and re-arming runs even when handling the action failed or
 * timed out: one bad firing must never leave the app without a pending alarm.
 */
class DailyReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                guarded("handle ${intent.action}") {
                    // goAsync() gives roughly 10 s; stay well inside it.
                    withTimeoutOrNull(HANDLE_TIMEOUT_MS) { handle(app, intent) }
                }
                guarded("re-arm") { DailyReminders.reschedule(app) }
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun handle(app: Context, intent: Intent) {
        when (intent.action) {
            DailyReminders.ACTION_FIRE -> {
                val slot = ReminderSlot.entries.firstOrNull { it.name == intent.getStringExtra(DailyReminders.EXTRA_SLOT) }
                    ?: return
                val trigger = intent.getLongExtra(DailyReminders.EXTRA_TRIGGER, System.currentTimeMillis())
                DailyReminders.handleFire(app, slot, trigger)
            }
            DailyReminders.ACTION_MUTE ->
                withKindAndDate(intent) { kind, date -> DailyReminders.handleMute(app, kind, date) }
            DailyReminders.ACTION_REMIND_ONCE ->
                withKindAndDate(intent) { kind, date -> DailyReminders.handleRemindOnce(app, kind, date) }
            DailyReminders.ACTION_DISABLE_AHEAD -> DailyReminders.handleDisableAhead(app)
            // BOOT_COMPLETED / MY_PACKAGE_REPLACED: nothing to do, the re-arm after this does it all.
        }
    }

    /** Both notification buttons carry the same two extras: the kind, and the notification's fire date. */
    private inline fun withKindAndDate(intent: Intent, block: (DailyReminderKind, LocalDate) -> Unit) {
        val kind = DailyReminderKind.fromId(intent.getStringExtra(DailyReminders.EXTRA_KIND)) ?: return
        val day = intent.getLongExtra(DailyReminders.EXTRA_FIRE_DATE, Long.MIN_VALUE)
        if (day == Long.MIN_VALUE) return
        block(kind, LocalDate.ofEpochDay(day))
    }

    /** Logs and swallows everything except cancellation (an uncaught exception here would crash the app). */
    private suspend fun guarded(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w(TAG, "Daily reminder: $what failed", t)
        }
    }

    private companion object {
        const val TAG = "DailyReminders"
        const val HANDLE_TIMEOUT_MS = 8_000L
    }
}