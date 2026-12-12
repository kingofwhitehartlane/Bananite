package ir.mums.stufood.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ir.mums.stufood.BananiteApp
import ir.mums.stufood.data.StufoodRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HomeViewModel(
    private val repo: StufoodRepository = BananiteApp.instance.repository
) : ViewModel() {
    private val _isLoggedIn = MutableStateFlow(repo.isLoggedIn())
    val isLoggedIn: StateFlow<Boolean> = _isLoggedIn
    
    // Observe the repository's student name state directly
    val studentName: StateFlow<String?> = repo.studentName
    
    // Prefs are Flows; expose them as StateFlows with sensible defaults for the UI.
    val animationType: StateFlow<String> = BananiteApp.instance.userPrefs.animationType.stateIn(
        viewModelScope,
        SharingStarted.Lazily,
        "smooth"
    )

    val bounciness: StateFlow<String> = BananiteApp.instance.userPrefs.bounciness.stateIn(
        viewModelScope,
        SharingStarted.Lazily,
        "medium"
    )

    val welcomeNameEnabled: StateFlow<Boolean> = BananiteApp.instance.userPrefs.welcomeNameEnabled.stateIn(
        viewModelScope, SharingStarted.Lazily, true
    )
    val disableAllAnimations: StateFlow<Boolean> = BananiteApp.instance.userPrefs.disableAllAnimations.stateIn(
        viewModelScope, SharingStarted.Lazily, false
    )

    val hapticFeedbackEnabled = BananiteApp.instance.userPrefs.hapticFeedbackEnabled

    fun refresh() {
        _isLoggedIn.value = repo.isLoggedIn()
    }

    fun loadStudentName() {
        // If the name is already in the repo (from login), it will be emitted automatically.
        // If it's null (edge case), we fetch it.
        if (repo.studentName.value == null) {
            viewModelScope.launch {
                // Welcome name turned off: nothing shows the name, so don't fetch it.
                if (!BananiteApp.instance.userPrefs.welcomeNameEnabled.first()) return@launch
                try {
                    repo.fetchStudentFullName()
                } catch (t: Throwable) {
                    // silent
                }
            }
        }
    }

    fun logout(onLoggedOut: () -> Unit) {
        viewModelScope.launch {
            repo.clearSession()
            _isLoggedIn.value = false
            onLoggedOut()
        }
    }
}