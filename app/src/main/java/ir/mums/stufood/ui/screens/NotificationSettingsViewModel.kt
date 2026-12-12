package ir.mums.stufood.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ir.mums.stufood.BananiteApp
import ir.mums.stufood.data.UserPrefs
import ir.mums.stufood.service.LiveSupport
import ir.mums.stufood.service.WeeklyReminder
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** State + actions for Settings > Notifications. New notification sections go here. */
class NotificationSettingsViewModel(
    private val prefs: UserPrefs = BananiteApp.instance.userPrefs
) : ViewModel() {

    // ---- Buy food ----
    val runInBackground: StateFlow<Boolean> =
        prefs.runInBackground.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val liveNotifications: StateFlow<Boolean> =
        prefs.liveNotifications.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val foodFoundSound: StateFlow<Boolean> =
        prefs.foodFoundSound.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    // ---- Weekly reservation reminder ----
    val weekReminderEnabled: StateFlow<Boolean> =
        prefs.weekReminderEnabled.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val weekReminderDay: StateFlow<Int> =
        prefs.weekReminderDay.stateIn(viewModelScope, SharingStarted.Eagerly, UserPrefs.DEFAULT_WEEK_REMINDER_DAY)
    val weekReminderHour: StateFlow<Int> =
        prefs.weekReminderHour.stateIn(viewModelScope, SharingStarted.Eagerly, UserPrefs.DEFAULT_WEEK_REMINDER_HOUR)
    val weekReminderMinute: StateFlow<Int> =
        prefs.weekReminderMinute.stateIn(viewModelScope, SharingStarted.Eagerly, UserPrefs.DEFAULT_WEEK_REMINDER_MINUTE)
    val weekReminderSkipNext: StateFlow<Boolean> =
        prefs.weekReminderSkipNext.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val weekReminderMutedUntil: StateFlow<Long> =
        prefs.weekReminderMutedUntil.stateIn(viewModelScope, SharingStarted.Eagerly, 0L)

    val hapticFeedbackEnabled: StateFlow<Boolean> =
        prefs.hapticFeedbackEnabled.stateIn(viewModelScope, SharingStarted.Lazily, true)

    /** Fixed for the life of the process, so it's read once. */
    val liveSupport: LiveSupport.Status = LiveSupport.status()

    fun setRunInBackground(on: Boolean) { viewModelScope.launch { prefs.saveRunInBackground(on) } }
    fun setLiveNotifications(on: Boolean) { viewModelScope.launch { prefs.saveLiveNotifications(on) } }
    fun setFoodFoundSound(on: Boolean) { viewModelScope.launch { prefs.saveFoodFoundSound(on) } }

    // The alarm itself is re-armed by BananiteApp, which watches these values.
    fun setWeekReminderEnabled(on: Boolean) { viewModelScope.launch { prefs.saveWeekReminderEnabled(on) } }
    fun setWeekReminderTime(day: Int, hour: Int, minute: Int) {
        viewModelScope.launch { prefs.saveWeekReminderTime(day, hour, minute) }
    }
    fun setWeekReminderSkipNext(skip: Boolean) { viewModelScope.launch { prefs.saveWeekReminderSkipNext(skip) } }
    fun setWeekReminderMutedWeeks(weeks: Int) {
        viewModelScope.launch {
            val until = WeeklyReminder.muteUntilForWeeks(
                weeks = weeks.coerceIn(0, 5),
                day = prefs.weekReminderDay.first(),
                hour = prefs.weekReminderHour.first(),
                minute = prefs.weekReminderMinute.first()
            )
            prefs.saveWeekReminderMutedUntil(until)

            // The new mute model replaces the old one-shot skip flag.
            prefs.saveWeekReminderSkipNext(false)
        }
    }
}