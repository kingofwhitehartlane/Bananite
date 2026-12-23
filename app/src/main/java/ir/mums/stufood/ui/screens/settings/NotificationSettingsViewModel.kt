package ir.mums.stufood.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ir.mums.stufood.BananiteApp
import ir.mums.stufood.data.DailyReminderKind
import ir.mums.stufood.data.UserPrefs
import ir.mums.stufood.service.DailyReminders
import ir.mums.stufood.service.LiveSupport
import ir.mums.stufood.service.WeeklyReminder
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Units of the "Mute reminders" control, with the longest mute each one offers. */
enum class MuteUnit(val label: String, val singular: String, val max: Int) {
    DAYS("Days", "day", 6),
    WEEKS("Weeks", "week", 4),
    MONTHS("Months", "month", 3)
}

/** State + actions for Settings > Notifications. New notification sections go here. */
class NotificationSettingsViewModel(
    private val prefs: UserPrefs = BananiteApp.instance.userPrefs
) : ViewModel() {

    // ---- Mute ----
    val muteAll: StateFlow<Boolean> =
        prefs.muteAll.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val notifyPurchaseWhenMuted: StateFlow<Boolean> =
        prefs.notifyPurchaseWhenMuted.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val remindersMutedUntil: StateFlow<Long> =
        prefs.remindersMutedUntil.stateIn(viewModelScope, SharingStarted.Eagerly, 0L)
    val disableAllAnimations: StateFlow<Boolean> =
        prefs.disableAllAnimations.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setMuteAll(on: Boolean) { viewModelScope.launch { prefs.saveMuteAll(on) } }

    fun setNotifyPurchaseWhenMuted(on: Boolean) {
        viewModelScope.launch { prefs.saveNotifyPurchaseWhenMuted(on) }
    }

    /** [amount] 0 = unmute. Counted from now, in [unit]s. */
    fun muteReminders(amount: Int, unit: MuteUnit) {
        viewModelScope.launch {
            val n = amount.coerceIn(0, unit.max).toLong()
            val now = DailyReminders.now()
            val until = when (unit) {
                MuteUnit.DAYS -> now.plusDays(n)
                MuteUnit.WEEKS -> now.plusWeeks(n)
                MuteUnit.MONTHS -> now.plusMonths(n)
            }
            prefs.saveRemindersMutedUntil(if (n == 0L) 0L else until.toInstant().toEpochMilli())
        }
    }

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

    val lowCreditEnabled: StateFlow<Boolean> =
        prefs.lowCreditEnabled.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    fun setLowCreditEnabled(on: Boolean) { viewModelScope.launch { prefs.saveLowCreditEnabled(on) } }

    // ---- Daily reminders (night before / on the day) ----
    val nightReminderEnabled: StateFlow<Boolean> =
        prefs.nightReminderEnabled.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val nightReminderBuy: StateFlow<Boolean> =
        prefs.nightReminderBuy.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val nightReminderReserved: StateFlow<Boolean> =
        prefs.nightReminderReserved.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val dayReminderEnabled: StateFlow<Boolean> =
        prefs.dayReminderEnabled.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val dayReminderBuy: StateFlow<Boolean> =
        prefs.dayReminderBuy.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val dayReminderReserved: StateFlow<Boolean> =
        prefs.dayReminderReserved.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val excludeWeekend: StateFlow<Boolean> =
        prefs.excludeWeekend.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val aheadReminderEnabled: StateFlow<Boolean> =
        prefs.aheadReminderEnabled.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** "Muted until" (epoch day) per kind. Notification buttons write the same values. */
    val dailyMutedUntil: Map<DailyReminderKind, StateFlow<Long>> =
        DailyReminderKind.entries.associateWith { kind ->
            prefs.dailyMutedUntil(kind).stateIn(viewModelScope, SharingStarted.Eagerly, 0L)
        }

    /** Pending one-day "remind me tomorrow" overrides (epoch day), per kind. 0 = none. */
    val dailyRemindOnce: Map<DailyReminderKind, StateFlow<Long>> =
        DailyReminderKind.entries.associateWith { kind ->
            prefs.dailyRemindOnce(kind).stateIn(viewModelScope, SharingStarted.Eagerly, 0L)
        }

    fun cancelDailyRemindOnce(kinds: List<DailyReminderKind>) {
        viewModelScope.launch { kinds.forEach { prefs.saveDailyRemindOnce(it, 0) } }
    }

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

    // The alarms are re-armed by BananiteApp, which watches the switches.
    fun setNightReminderEnabled(on: Boolean) { viewModelScope.launch { prefs.saveNightReminderEnabled(on) } }
    fun setNightReminderBuy(on: Boolean) { viewModelScope.launch { prefs.saveNightReminderBuy(on) } }
    fun setNightReminderReserved(on: Boolean) { viewModelScope.launch { prefs.saveNightReminderReserved(on) } }
    fun setDayReminderEnabled(on: Boolean) { viewModelScope.launch { prefs.saveDayReminderEnabled(on) } }
    fun setDayReminderBuy(on: Boolean) { viewModelScope.launch { prefs.saveDayReminderBuy(on) } }
    fun setDayReminderReserved(on: Boolean) { viewModelScope.launch { prefs.saveDayReminderReserved(on) } }
    fun setExcludeWeekend(on: Boolean) { viewModelScope.launch { prefs.saveExcludeWeekend(on) } }
    fun setAheadReminderEnabled(on: Boolean) { viewModelScope.launch { prefs.saveAheadReminderEnabled(on) } }

    /**
     * Manual mute for a whole group (both night kinds, or both day kinds).
     * [amount] 0 = unmute. Days go up to 6, weeks up to 5 (the dropdown only offers those).
     */
    fun setDailyMute(kinds: List<DailyReminderKind>, amount: Int, weeks: Boolean) {
        viewModelScope.launch {
            val days = if (weeks) amount.coerceIn(0, 5) * 7 else amount.coerceIn(0, 6)
            val now = DailyReminders.now()
            // Each kind starts from its own next pending firing, so "1 day" really is one firing.
            kinds.forEach { k ->
                prefs.saveDailyMutedUntil(listOf(k), DailyReminders.muteUntilEpochDay(k, days, now))
            }
        }
    }
}
