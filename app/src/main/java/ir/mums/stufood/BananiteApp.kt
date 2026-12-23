package ir.mums.stufood

import android.app.Application
import ir.mums.stufood.data.InMemoryCookieJar
import ir.mums.stufood.data.StufoodRepository
import ir.mums.stufood.data.UserPrefs
import ir.mums.stufood.data.history.FoodHistoryStore
import ir.mums.stufood.service.DailyReminders
import ir.mums.stufood.service.LowCreditReminder
import ir.mums.stufood.service.WeeklyReminder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Application-wide singletons. We keep one Repository + one CookieJar for the whole
 * app process so the session survives configuration changes (rotations, theme toggle).
 */
class BananiteApp : Application() {

    val cookieJar by lazy { InMemoryCookieJar() }
    val repository by lazy { StufoodRepository(cookieJar, this) }
    val userPrefs by lazy { UserPrefs(this) }

    /** Local food history (SQLite). Opened lazily; all of its writes run on its own background thread. */
    val foodHistory by lazy { FoodHistoryStore(this, userPrefs) { repository.sessionEpoch.value } }
    val updateManager by lazy { ir.mums.stufood.data.UpdateManager(this, userPrefs) }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        instance = this

        // Keep the weekly reservation reminder's alarm in sync with the settings. Runs once at
        // startup and again whenever the toggle / day / time change (including resets to default).
        WeeklyReminder.ensureChannel(this)
        appScope.launch {
            combine(
                userPrefs.weekReminderEnabled,
                userPrefs.weekReminderDay,
                userPrefs.weekReminderHour,
                userPrefs.weekReminderMinute
            ) { enabled, day, hour, minute -> listOf(enabled, day, hour, minute) }
                .distinctUntilChanged()
                .collect { (enabled, day, hour, minute) ->
                    WeeklyReminder.apply(this@BananiteApp, enabled as Boolean, day as Int, hour as Int, minute as Int)
                }
        }

        // The low-credit check runs one hour before the weekly slot, even if that reminder is off.
        LowCreditReminder.ensureChannel(this)
        appScope.launch {
            combine(
                userPrefs.lowCreditEnabled,
                userPrefs.weekReminderDay,
                userPrefs.weekReminderHour,
                userPrefs.weekReminderMinute
            ) { enabled, day, hour, minute -> listOf(enabled, day, hour, minute) }
                .distinctUntilChanged()
                .collect { (enabled, day, hour, minute) ->
                    LowCreditReminder.apply(this@BananiteApp, enabled as Boolean, day as Int, hour as Int, minute as Int)
                }
        }

        // Same for the night-before / on-the-day food reminders: one alarm per slot, armed while
        // a reminder that uses the slot is switched on OR a one-day "remind me tomorrow" override
        // is pending for it.
    DailyReminders.ensureChannels(this)
    DailyReminders.watch(this, appScope, userPrefs)
    }

    companion object {
        lateinit var instance: BananiteApp
            private set
    }
}
