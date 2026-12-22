package ir.mums.stufood.ui.screens.settings

import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ir.mums.stufood.BananiteApp
import ir.mums.stufood.data.BackupKind
import ir.mums.stufood.data.BackupManager
import ir.mums.stufood.data.UserPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Settings → Data / Preference Management: resetting settings, forgetting the saved login,
 * clearing the food history, and backing the same data up to / restoring it from a file.
 */
class DataManagementViewModel(
    private val prefs: UserPrefs = BananiteApp.instance.userPrefs
) : ViewModel() {

    val hapticFeedbackEnabled: Flow<Boolean> = prefs.hapticFeedbackEnabled
    val animationsEnabled: Flow<Boolean> = prefs.disableAllAnimations.map { !it }

    // -----------------------------------------------------------------------
    // RESET
    // -----------------------------------------------------------------------

    val themeIsDefault = prefs.themeSettingsAreDefault
    val notificationsAreDefault = prefs.notificationSettingsAreDefault
    val animationsAreDefault = prefs.animationSettingsAreDefault
    val updatesAreDefault = prefs.updateSettingsAreDefault

    fun resetToDefaults() { viewModelScope.launch { prefs.resetToDefaults() } }
    fun resetThemeSettings() { viewModelScope.launch { prefs.resetThemeSettings() } }
    fun resetNotificationSettings() { viewModelScope.launch { prefs.resetNotificationSettings() } }
    fun resetAnimationSettings() { viewModelScope.launch { prefs.resetAnimationSettings() } }
    fun resetUpdateSettings() { viewModelScope.launch { prefs.resetUpdateSettings() } }

    // -----------------------------------------------------------------------
    // SAVED LOGIN / FOOD HISTORY
    // -----------------------------------------------------------------------

    /** True while a student ID / password is actually remembered on this device. */
    val hasSavedLogin: StateFlow<Boolean> =
        prefs.username.map { it.isNotBlank() }
            .stateIn(viewModelScope, SharingStarted.Lazily, false)

    /**
     * Forgets the remembered login. Only wipes the stored credentials: the current in-memory
     * session stays signed in until the user logs out from the home screen.
     */
    fun forgetSavedLogin() {
        prefs.clearCredentials()
    }

    private val history get() = BananiteApp.instance.foodHistory

    /** How many meals are stored right now (drives the "clear" row's subtitle). */
    val historyEntryCount: StateFlow<Int> =
        history.entryCount.stateIn(viewModelScope, SharingStarted.Lazily, 0)

    fun clearFoodHistory() = history.clearAll()

    // -----------------------------------------------------------------------
    // BACKUP / RESTORE
    // -----------------------------------------------------------------------

    /** What a backup file holds, waiting for the user to confirm applying it. */
    class PendingRestore(val json: JSONObject, val preview: BackupManager.Preview)

    // A channel, not a SharedFlow: a message sent while the screen is being recreated
    // (rotation) waits for the next collector instead of being dropped.
    private val _messages = Channel<String>(Channel.BUFFERED)

    /** One-off results for the snackbar. */
    val messages: Flow<String> = _messages.receiveAsFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _pendingRestore = MutableStateFlow<PendingRestore?>(null)
    val pendingRestore: StateFlow<PendingRestore?> = _pendingRestore.asStateFlow()

    private fun say(text: String) { _messages.trySend(text) }

    /**
     * Runs [block] with [busy] up. Returns false (and does nothing) when another backup or
     * restore step is already running, so two quick taps can never overlap two operations
     * or drop the busy flag while one of them is still working.
     */
    private fun runExclusive(block: suspend () -> Unit): Boolean {
        if (!_busy.compareAndSet(false, true)) return false
        viewModelScope.launch {
            try {
                block()
            } finally {
                _busy.value = false
            }
        }
        return true
    }

    /** Writes the chosen backup to [uri] (a file the user picked). */
    fun backup(kind: BackupKind, uri: Uri) {
        runExclusive {
            try {
                val json = BackupManager.build(kind, prefs, history)
                // Not cancellable: leaving the screen must not stop the write half way through the file.
                withContext(NonCancellable) { BackupManager.write(BananiteApp.instance, uri, json) }
                say("Backup saved")
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "Couldn't write the backup", t)
                say("Couldn't save the backup")
            }
        }
    }

    /** Reads the picked file and asks the screen to confirm before anything is changed. */
    fun prepareRestore(uri: Uri) {
        runExclusive {
            try {
                val json = BackupManager.read(BananiteApp.instance, uri)
                _pendingRestore.value = PendingRestore(json, BackupManager.preview(json))
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                say(e.message ?: "That file can't be restored")
            } catch (t: Throwable) {
                Log.w(TAG, "Couldn't read the backup", t)
                say("Couldn't read that file")
            }
        }
    }

    fun cancelRestore() { _pendingRestore.value = null }

    fun confirmRestore() {
        val pending = _pendingRestore.value ?: return
        val started = runExclusive {
            try {
                // Not cancellable: leaving the screen mid-restore must not leave half the data applied.
                say(withContext(NonCancellable) { BackupManager.restore(pending.json, prefs, history) })
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "Couldn't restore the backup", t)
                say("The restore didn't finish. Some data may not have been applied.")
            }
        }
        if (started) _pendingRestore.value = null
    }

    private companion object {
        const val TAG = "DataManagement"
    }
}
