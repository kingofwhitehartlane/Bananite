package ir.mums.stufood.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ir.mums.stufood.BananiteApp
import ir.mums.stufood.data.UserPrefs
import ir.mums.stufood.service.LiveSupport
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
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

    val hapticFeedbackEnabled: StateFlow<Boolean> =
        prefs.hapticFeedbackEnabled.stateIn(viewModelScope, SharingStarted.Lazily, true)

    /** Fixed for the life of the process, so it's read once. */
    val liveSupport: LiveSupport.Status = LiveSupport.status()

    fun setRunInBackground(on: Boolean) { viewModelScope.launch { prefs.saveRunInBackground(on) } }
    fun setLiveNotifications(on: Boolean) { viewModelScope.launch { prefs.saveLiveNotifications(on) } }
    fun setFoodFoundSound(on: Boolean) { viewModelScope.launch { prefs.saveFoodFoundSound(on) } }
}