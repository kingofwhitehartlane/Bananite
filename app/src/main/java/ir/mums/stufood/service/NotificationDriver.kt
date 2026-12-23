package ir.mums.stufood.service

import android.app.NotificationManager
import android.content.Context
import ir.mums.stufood.BananiteApp
import ir.mums.stufood.service.AutoSearchBridge.Phase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Draws the notifications of one auto-search session. Shared by the service and [InProcessNotifier]. */
internal object NotificationDriver {

    /**
     * Returns when the session is over: stopped (IDLE) or finished with a result.
     * [showOngoing] = false posts only the final result (food found / purchased / failed).
     */
    suspend fun drive(ctx: Context, hosted: Boolean, showOngoing: Boolean = true) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        // "Mute all": no result notification. The foreground service still has to keep its
        // (silent) running notification, because Android requires one.
        val muted = BananiteApp.instance.userPrefs.muteAll.first()
        val drawOngoing = showOngoing && (hosted || !muted)
        coroutineScope {
            // Repaint once a second: moves the progress bar and the "next check in" text.
            val heartbeat = launch {
                while (drawOngoing) {
                    delay(1_000)
                    val s = AutoSearchBridge.snapshot.value
                    if (s.phase.isOngoing) nm.notify(LiveNotifications.LIVE_ID, LiveNotifications.buildLive(ctx, s, hosted))
                }
            }
            // Important transitions are drawn immediately.
            var last: Phase? = null
            AutoSearchBridge.snapshot.first { s ->
                if (s.phase == last) return@first false
                last = s.phase
                when {
                    s.phase == Phase.IDLE -> true
                    s.phase.isTerminal -> {
                        if (!muted) nm.notify(LiveNotifications.RESULT_ID, LiveNotifications.buildResult(ctx, s))
                        true
                    }
                    else -> {
                        if (drawOngoing && s.phase == Phase.BUYING) {
                            nm.notify(LiveNotifications.LIVE_ID, LiveNotifications.buildLive(ctx, s, hosted))
                        }
                        false
                    }
                }
            }
            heartbeat.cancel()
        }
    }
}

/**
 * Notifications WITHOUT the background service ("Run in the background" off).
 *  - [showOngoing] = true  (Live notifications on): live notification while searching + result.
 *  - [showOngoing] = false (both off): only the normal result notification.
 * Lives and dies with the app process; the ongoing notification times out by itself if updates stop.
 */
object InProcessNotifier {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    fun start(context: Context, showOngoing: Boolean) {
        val app = context.applicationContext
        job?.cancel()
        LiveNotifications.ensureChannels(app)
        val nm = app.getSystemService(NotificationManager::class.java)
        if (showOngoing) {
            nm.notify(LiveNotifications.LIVE_ID, LiveNotifications.buildLive(app, AutoSearchBridge.snapshot.value, hosted = false))
        }
        job = scope.launch {
            try {
                NotificationDriver.drive(app, hosted = false, showOngoing = showOngoing)
            } finally {
                nm.cancel(LiveNotifications.LIVE_ID)
            }
        }
    }
}
