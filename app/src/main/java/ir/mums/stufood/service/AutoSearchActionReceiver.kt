package ir.mums.stufood.service

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ir.mums.stufood.BananiteApp
import ir.mums.stufood.ui.screens.stopNotificationSound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AutoSearchActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val nm = app.getSystemService(NotificationManager::class.java)

        when (intent.action) {
            ACTION_STOP -> {
                AutoSearchBridge.requestStopAndClose()
                nm.cancel(LiveNotifications.RESULT_ID)
                nm.cancel(LiveNotifications.LIVE_ID)
                app.stopService(Intent(app, AutoSearchService::class.java))
            }

            ACTION_TOGGLE_SOUND -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.Default).launch {
                    try {
                        val prefs = BananiteApp.instance.userPrefs
                        val newValue = !prefs.foodFoundSound.first()
                        prefs.saveFoodFoundSound(newValue)
                        AutoSearchBridge.setSound(newValue)
                        if (!newValue) stopNotificationSound()

                        val s = AutoSearchBridge.snapshot.value
                        if (s.phase.isOngoing) {
                            nm.notify(
                                LiveNotifications.LIVE_ID,
                                LiveNotifications.buildLive(app, s, hosted = AutoSearchService.isRunning)
                            )
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_STOP = "ir.mums.stufood.action.STOP_AUTO_SEARCH"
        const val ACTION_TOGGLE_SOUND = "ir.mums.stufood.action.TOGGLE_FOOD_SOUND"
    }
}