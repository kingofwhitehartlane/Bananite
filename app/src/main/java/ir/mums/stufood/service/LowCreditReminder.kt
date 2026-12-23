package ir.mums.stufood.service

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import ir.mums.stufood.BananiteApp
import ir.mums.stufood.R
import ir.mums.stufood.data.net.StufoodEndpoints
import ir.mums.stufood.util.LowCredit
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.first

/**
 * "Low credit" notification, always judged by the credit in the local history table.
 *
 * It is checked every time a fresh balance is saved, and once a week, one hour before the
 * weekly reservation reminder's day and time (whether or not that reminder is switched on
 * or muted). One on/off switch controls both; there is no timed mute.
 */
object LowCreditReminder {

    private const val CH_CREDIT = "low_credit"
    private const val NOTIF_ID = 4401
    private const val REQ_ALARM = 4410
    private const val REQ_OPEN_APP = 4411
    private const val REQ_OPEN_SITE = 4412

    const val ACTION_FIRE = "ir.mums.stufood.action.LOW_CREDIT_FIRE"

    private val TEHRAN: ZoneId = ZoneId.of("Asia/Tehran")

    fun ensureChannel(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CH_CREDIT, "Low credit", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Tells you when your credit is 50,000T or below"
            }
        )
    }

    /** One hour before the next weekly reminder slot that is more than an hour away. */
    private fun nextTriggerMillis(day: Int, hour: Int, minute: Int): Long {
        val inOneHour = ZonedDateTime.ofInstant(Instant.now().plusSeconds(3600), TEHRAN)
        return WeeklyReminder.nextTriggerMillis(day, hour, minute, inOneHour) - 3_600_000L
    }

    suspend fun reschedule(ctx: Context) {
        val p = BananiteApp.instance.userPrefs
        apply(ctx, p.lowCreditEnabled.first(), p.weekReminderDay.first(), p.weekReminderHour.first(), p.weekReminderMinute.first())
    }

    fun apply(ctx: Context, enabled: Boolean, day: Int, hour: Int, minute: Int) {
        val pi = PendingIntent.getBroadcast(
            ctx, REQ_ALARM,
            Intent(ctx, WeeklyReminderReceiver::class.java).setAction(ACTION_FIRE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        if (enabled) {
            ExactAlarms.set(ctx, nextTriggerMillis(day, hour, minute), pi)
        } else {
            ctx.getSystemService(AlarmManager::class.java).cancel(pi)
            dismiss(ctx)
        }
    }

    /** Posts the notification if the stored credit is low, and removes it if it no longer is. */
    suspend fun check(ctx: Context) {
        val app = BananiteApp.instance
        if (!app.userPrefs.lowCreditEnabled.first()) return
        if (app.userPrefs.muteAll.first()) return
        val credit = app.foodHistory.storedCredit() ?: return
        if (LowCredit.isLow(credit)) show(ctx, credit) else dismiss(ctx)
    }

    private fun show(ctx: Context, credit: String) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return
        ensureChannel(ctx)

        val site = PendingIntent.getActivity(
            ctx, REQ_OPEN_SITE,
            Intent(Intent.ACTION_VIEW, Uri.parse(StufoodEndpoints.BASE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val text = "Your credit is $credit. Top it up on the Stufood website."
        val builder = NotificationCompat.Builder(ctx, CH_CREDIT)
            .setSmallIcon(R.drawable.ic_stat_bananite)
            .setContentTitle("Low credit: $credit")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            // Every fresh balance re-posts this; don't alert again while it is still showing.
            .setOnlyAlertOnce(true)
            .addAction(0, "Open Stufood", site)

        ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.let { launch ->
            builder.setContentIntent(
                PendingIntent.getActivity(
                    ctx, REQ_OPEN_APP, launch,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
        }
        nm.notify(NOTIF_ID, builder.build())
    }

    private fun dismiss(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
    }
}
