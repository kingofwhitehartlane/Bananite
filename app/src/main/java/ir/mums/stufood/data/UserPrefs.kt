package ir.mums.stufood.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.security.GeneralSecurityException

// 1. Standard DataStore for NON-SENSITIVE UI/Animation settings
private val Context.uiDataStore: DataStore<Preferences> by preferencesDataStore(name = "ui_prefs")

class UserPrefs(private val context: Context) {

    // 2. Encrypted SharedPreferences for SENSITIVE credentials
    // Backed by Android Keystore (AES256-GCM). Keys are hardware-bound and NOT backed up.
    private val securePrefs: SharedPreferences = createSecurePrefs()

    /**
     * Opens the encrypted store exactly as before (same file, same key scheme), so
     * existing users' saved logins keep working after an update.
     *
     * Failure handling, most careful first:
     *  1. Any failure -> try once more (the Keystore can be briefly unavailable).
     *  2. Still failing with a crypto/IO error -> the file is unreadable for good
     *     (typically restored from a backup without its Keystore key). Only then is
     *     it deleted and recreated empty; the user just types their password again.
     *  3. Anything else is rethrown untouched, so a valid file is never wiped for
     *     an unexpected reason.
     */
    private fun createSecurePrefs(): SharedPreferences {
        fun open(): SharedPreferences = EncryptedSharedPreferences.create(
            context,
            SECURE_PREFS_FILE,
            MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        return try {
            open()
        } catch (first: Exception) {
            Log.w(TAG, "Encrypted prefs failed to open, retrying once", first)
            try {
                open()
            } catch (second: Exception) {
                if (second !is GeneralSecurityException && second !is IOException) throw second
                Log.e(TAG, "Encrypted prefs unreadable; resetting saved credentials", second)
                context.deleteSharedPreferences(SECURE_PREFS_FILE)
                open()
            }
        }
    }

    companion object {
        private const val TAG = "UserPrefs"
        private const val SECURE_PREFS_FILE = "secure_user_prefs"

        // Secure Keys (Stored in EncryptedSharedPreferences)
        private const val KEY_USERNAME = "username"
        private const val KEY_PASSWORD = "password"
        private const val KEY_REMEMBER = "remember"

        /** Default gap between automatic searches on the Buy Food screen. */
        const val DEFAULT_AUTO_SEARCH_INTERVAL_MS = 3_000L

        // UI Keys (Stored in DataStore)
        private val ANIMATION_TYPE = stringPreferencesKey("animation_type")
        private val BOUNCINESS = stringPreferencesKey("bounciness")
        private val CREDIT_TRANSITION = stringPreferencesKey("credit_transition")
        private val THEME_MODE = stringPreferencesKey("theme_mode")
        private val PURE_BLACK = booleanPreferencesKey("pure_black")
        private val COLOR_SCHEME = stringPreferencesKey("color_scheme")
        private val WELCOME_NAME_ENABLED = booleanPreferencesKey("welcome_name_enabled")
        private val DISABLE_ALL_ANIMATIONS = booleanPreferencesKey("disable_all_animations")
        private val HAPTIC_ENABLED = booleanPreferencesKey("haptic_enabled")
        private val AUTO_SEARCH_INTERVAL = longPreferencesKey("auto_search_interval_ms")
        private val WHEEL_3D = booleanPreferencesKey("wheel_3d_enabled")
        private val AUTO_UPDATE = booleanPreferencesKey("auto_update_enabled")
        private val PERSIAN_FONT = stringPreferencesKey("persian_font")

        // Food history: the student id to save history for instead of the saved login's id.
        // Deliberately NOT removed by any reset: it is data about the history, not a UI setting.
        private val HISTORY_CUSTOM_USER_ID = stringPreferencesKey("history_custom_user_id")

        // Notifications -> Buy food. All default to OFF so updating never changes behaviour.
        private val RUN_IN_BACKGROUND = booleanPreferencesKey("run_in_background")
        private val LIVE_NOTIFICATIONS = booleanPreferencesKey("live_notifications")
        private val SETUP_PROMPT_DONE = booleanPreferencesKey("autosearch_setup_prompt_done")
        private val FOOD_FOUND_SOUND = booleanPreferencesKey("food_found_sound")

        // Notifications -> Weekly reservation reminder. Default ON.
        private val WEEK_REMINDER_ENABLED = booleanPreferencesKey("week_reminder_enabled")
        private val WEEK_REMINDER_DAY = intPreferencesKey("week_reminder_day")       // 0 = Saturday .. 6 = Friday
        private val WEEK_REMINDER_HOUR = intPreferencesKey("week_reminder_hour")
        private val WEEK_REMINDER_MINUTE = intPreferencesKey("week_reminder_minute")
        private val WEEK_REMINDER_SKIP_NEXT = booleanPreferencesKey("week_reminder_skip_next")
        private val WEEK_REMINDER_MUTED_UNTIL = longPreferencesKey("week_reminder_muted_until")

        /** Default reminder slot: Wednesday (چهارشنبه) evening. Day index counts from Saturday. */
        const val DEFAULT_WEEK_REMINDER_DAY = 4
        const val DEFAULT_WEEK_REMINDER_HOUR = 20
        const val DEFAULT_WEEK_REMINDER_MINUTE = 0

        // Notifications -> Daily reminders. The night-before reminder defaults ON, the
        // on-the-day reminder defaults OFF; the per-type switches default ON inside them.
        private val NIGHT_REMINDER_ENABLED = booleanPreferencesKey("night_reminder_enabled")
        private val NIGHT_REMINDER_BUY = booleanPreferencesKey("night_reminder_buy")
        private val NIGHT_REMINDER_RESERVED = booleanPreferencesKey("night_reminder_reserved")
        private val DAY_REMINDER_ENABLED = booleanPreferencesKey("day_reminder_enabled")
        private val DAY_REMINDER_BUY = booleanPreferencesKey("day_reminder_buy")
        private val DAY_REMINDER_RESERVED = booleanPreferencesKey("day_reminder_reserved")
        private val EXCLUDE_WEEKEND = booleanPreferencesKey("daily_reminder_exclude_weekend")

        /** "Muted until" per reminder kind: an epoch day (exclusive). Absent = not muted. */
        private fun muteKey(kind: DailyReminderKind) = longPreferencesKey("daily_mute_until_${kind.id}")

        /** Everything the daily reminders store, for the reset buttons. */
        private val DAILY_REMINDER_KEYS: List<Preferences.Key<*>> by lazy {
            listOf<Preferences.Key<*>>(
                NIGHT_REMINDER_ENABLED, NIGHT_REMINDER_BUY, NIGHT_REMINDER_RESERVED,
                DAY_REMINDER_ENABLED, DAY_REMINDER_BUY, DAY_REMINDER_RESERVED, EXCLUDE_WEEKEND
            ) + DailyReminderKind.entries.map { muteKey(it) }
        }
    }

    // -----------------------------------------------------------------------
    // SENSITIVE CREDENTIALS (Encrypted, wrapped in StateFlow to match old API)
    // -----------------------------------------------------------------------

    private val _username = MutableStateFlow(securePrefs.getString(KEY_USERNAME, "") ?: "")
    val username: Flow<String> = _username.asStateFlow()

    private val _password = MutableStateFlow(securePrefs.getString(KEY_PASSWORD, "") ?: "")
    val password: Flow<String> = _password.asStateFlow()

    private val _rememberMe = MutableStateFlow(securePrefs.getBoolean(KEY_REMEMBER, true))
    val rememberMe: Flow<Boolean> = _rememberMe.asStateFlow()

    val persianFont: Flow<String> = context.uiDataStore.data.map { it[PERSIAN_FONT] ?: "ganjnameh" }

    /** Student id the food history is saved for. Empty = follow the saved login. */
    val historyCustomUserId: Flow<String> =
        context.uiDataStore.data.map { it[HISTORY_CUSTOM_USER_ID] ?: "" }

    // -----------------------------------------------------------------------
    // NON-SENSITIVE UI SETTINGS (Standard DataStore)
    // -----------------------------------------------------------------------

    val animationType: Flow<String> = context.uiDataStore.data.map { it[ANIMATION_TYPE] ?: "smooth" }
    val bounciness: Flow<String> = context.uiDataStore.data.map { it[BOUNCINESS] ?: "medium" }
    val creditTransitionType: Flow<String> = context.uiDataStore.data.map { it[CREDIT_TRANSITION] ?: "fade" }
    val themeMode: Flow<String> = context.uiDataStore.data.map { it[THEME_MODE] ?: "system" }
    val pureBlack: Flow<Boolean> = context.uiDataStore.data.map { it[PURE_BLACK] ?: false }
    val colorScheme: Flow<String> = context.uiDataStore.data.map { it[COLOR_SCHEME] ?: "dynamic" }
    val welcomeNameEnabled: Flow<Boolean> = context.uiDataStore.data.map { it[WELCOME_NAME_ENABLED] ?: true }
    val disableAllAnimations: Flow<Boolean> = context.uiDataStore.data.map { it[DISABLE_ALL_ANIMATIONS] ?: false }
    val hapticFeedbackEnabled: Flow<Boolean> = context.uiDataStore.data.map { it[HAPTIC_ENABLED] ?: true }
    val wheel3dEnabled: Flow<Boolean> = context.uiDataStore.data.map { it[WHEEL_3D] ?: true }
    val autoUpdateEnabled: Flow<Boolean> = context.uiDataStore.data.map { it[AUTO_UPDATE] ?: true }

    /** Keep auto-search alive with the screen off / app in the background (foreground service). */
    val runInBackground: Flow<Boolean> = context.uiDataStore.data.map { it[RUN_IN_BACKGROUND] ?: false }

    /** Live status notification (Android 16 Live Updates: lock screen, status chip, Now Bar, Super Island). */
    val liveNotifications: Flow<Boolean> = context.uiDataStore.data.map { it[LIVE_NOTIFICATIONS] ?: false }

    /** Play the phone's notification sound when a new food shows up (default ON, like before). */
    val foodFoundSound: Flow<Boolean> = context.uiDataStore.data.map { it[FOOD_FOUND_SOUND] ?: true }

    /** Weekly "reserve the whole week" reminder (default ON). */
    val weekReminderEnabled: Flow<Boolean> = context.uiDataStore.data.map { it[WEEK_REMINDER_ENABLED] ?: true }
    /** Day of the week, counted from Saturday (0) to Friday (6), same order as the Persian week. */
    val weekReminderDay: Flow<Int> =
        context.uiDataStore.data.map { it[WEEK_REMINDER_DAY] ?: DEFAULT_WEEK_REMINDER_DAY }
    val weekReminderHour: Flow<Int> =
        context.uiDataStore.data.map { it[WEEK_REMINDER_HOUR] ?: DEFAULT_WEEK_REMINDER_HOUR }
    val weekReminderMinute: Flow<Int> =
        context.uiDataStore.data.map { it[WEEK_REMINDER_MINUTE] ?: DEFAULT_WEEK_REMINDER_MINUTE }
    /** The user tapped "Skip next week": the next scheduled reminder is swallowed once. */
    val weekReminderSkipNext: Flow<Boolean> = context.uiDataStore.data.map { it[WEEK_REMINDER_SKIP_NEXT] ?: false }
    /** Weekly reminders are muted until this epoch ms. 0 = not muted. */
    val weekReminderMutedUntil: Flow<Long> =
        context.uiDataStore.data.map { it[WEEK_REMINDER_MUTED_UNTIL] ?: 0L }

    /** The first-time "set up background auto-search" popup was answered (or dismissed for good). */
    // ---- Daily reminders ----
    val nightReminderEnabled: Flow<Boolean> = context.uiDataStore.data.map { it[NIGHT_REMINDER_ENABLED] ?: true }
    val nightReminderBuy: Flow<Boolean> = context.uiDataStore.data.map { it[NIGHT_REMINDER_BUY] ?: true }
    val nightReminderReserved: Flow<Boolean> = context.uiDataStore.data.map { it[NIGHT_REMINDER_RESERVED] ?: true }
    val dayReminderEnabled: Flow<Boolean> = context.uiDataStore.data.map { it[DAY_REMINDER_ENABLED] ?: false }
    val dayReminderBuy: Flow<Boolean> = context.uiDataStore.data.map { it[DAY_REMINDER_BUY] ?: true }
    val dayReminderReserved: Flow<Boolean> = context.uiDataStore.data.map { it[DAY_REMINDER_RESERVED] ?: true }
    val excludeWeekend: Flow<Boolean> = context.uiDataStore.data.map { it[EXCLUDE_WEEKEND] ?: true }

    /** Epoch day the kind is muted until (exclusive); 0 = not muted. */
    fun dailyMutedUntil(kind: DailyReminderKind): Flow<Long> =
        context.uiDataStore.data.map { it[muteKey(kind)] ?: 0L }

    val setupPromptDone: Flow<Boolean> = context.uiDataStore.data.map { it[SETUP_PROMPT_DONE] ?: false }

    /** Buy Food auto-search interval (ms). Only the interval is saved — never the toggles. */
    val autoSearchIntervalMs: Flow<Long> =
        context.uiDataStore.data.map { it[AUTO_SEARCH_INTERVAL] ?: DEFAULT_AUTO_SEARCH_INTERVAL_MS }

    // -----------------------------------------------------------------------
    // SAVE METHODS
    // -----------------------------------------------------------------------

    /**
     * Saves credentials only when [remember] is true. When it's false we deliberately
     * do NOT touch what's already stored — logging in once without the checkbox must
     * not erase a previously remembered login.
     */
    suspend fun saveCredentials(username: String, password: String, remember: Boolean) {
        if (!remember) return
        securePrefs.edit().apply {
            putString(KEY_USERNAME, username)
            putString(KEY_PASSWORD, password)
            putBoolean(KEY_REMEMBER, true)
            apply()
        }
        _username.value = username
        _password.value = password
        _rememberMe.value = true
    }

    fun clearCredentials() {
        securePrefs.edit().remove(KEY_USERNAME).remove(KEY_PASSWORD).remove(KEY_REMEMBER).apply()
        _username.value = ""
        _password.value = ""
        _rememberMe.value = true
    }

    suspend fun saveHistoryCustomUserId(id: String) {
        context.uiDataStore.edit {
            val clean = id.trim()
            if (clean.isEmpty()) it.remove(HISTORY_CUSTOM_USER_ID) else it[HISTORY_CUSTOM_USER_ID] = clean
        }
    }

    suspend fun saveAnimationType(type: String) { context.uiDataStore.edit { it[ANIMATION_TYPE] = type } }
    suspend fun saveBounciness(level: String) { context.uiDataStore.edit { it[BOUNCINESS] = level } }
    suspend fun saveCreditTransitionType(type: String) { context.uiDataStore.edit { it[CREDIT_TRANSITION] = type } }
    suspend fun saveThemeMode(mode: String) { context.uiDataStore.edit { it[THEME_MODE] = mode } }
    suspend fun savePureBlack(enabled: Boolean) { context.uiDataStore.edit { it[PURE_BLACK] = enabled } }
    suspend fun saveColorScheme(scheme: String) { context.uiDataStore.edit { it[COLOR_SCHEME] = scheme } }
    suspend fun saveWelcomeNameEnabled(enabled: Boolean) { context.uiDataStore.edit { it[WELCOME_NAME_ENABLED] = enabled } }
    suspend fun saveDisableAllAnimations(disabled: Boolean) { context.uiDataStore.edit { it[DISABLE_ALL_ANIMATIONS] = disabled } }
    suspend fun saveHapticFeedbackEnabled(enabled: Boolean) { context.uiDataStore.edit { it[HAPTIC_ENABLED] = enabled } }
    suspend fun savePersianFont(id: String) { context.uiDataStore.edit { it[PERSIAN_FONT] = id } }
    suspend fun saveAutoSearchInterval(ms: Long) { context.uiDataStore.edit { it[AUTO_SEARCH_INTERVAL] = ms } }
    suspend fun saveWheel3dEnabled(enabled: Boolean) { context.uiDataStore.edit { it[WHEEL_3D] = enabled } }
    suspend fun saveAutoUpdateEnabled(enabled: Boolean) { context.uiDataStore.edit { it[AUTO_UPDATE] = enabled } }
    suspend fun saveRunInBackground(enabled: Boolean) { context.uiDataStore.edit { it[RUN_IN_BACKGROUND] = enabled } }
    suspend fun saveLiveNotifications(enabled: Boolean) { context.uiDataStore.edit { it[LIVE_NOTIFICATIONS] = enabled } }
    suspend fun saveFoodFoundSound(enabled: Boolean) { context.uiDataStore.edit { it[FOOD_FOUND_SOUND] = enabled } }
    suspend fun saveSetupPromptDone(done: Boolean) { context.uiDataStore.edit { it[SETUP_PROMPT_DONE] = done } }
    suspend fun saveWeekReminderEnabled(enabled: Boolean) {
        context.uiDataStore.edit {
            it[WEEK_REMINDER_ENABLED] = enabled
            if (!enabled) {
                // Fresh start when it is turned back on.
                it.remove(WEEK_REMINDER_SKIP_NEXT)
                it.remove(WEEK_REMINDER_MUTED_UNTIL)
            }
        }
    }
    suspend fun saveWeekReminderTime(day: Int, hour: Int, minute: Int) {
        context.uiDataStore.edit {
            it[WEEK_REMINDER_DAY] = day.coerceIn(0, 6)
            it[WEEK_REMINDER_HOUR] = hour.coerceIn(0, 23)
            it[WEEK_REMINDER_MINUTE] = minute.coerceIn(0, 59)
        }
    }
    suspend fun saveWeekReminderSkipNext(skip: Boolean) { context.uiDataStore.edit { it[WEEK_REMINDER_SKIP_NEXT] = skip } }
    suspend fun saveWeekReminderMutedUntil(millis: Long) {
        context.uiDataStore.edit {
            if (millis > 0) {
                it[WEEK_REMINDER_MUTED_UNTIL] = millis
            } else {
                it.remove(WEEK_REMINDER_MUTED_UNTIL)
            }
        }
    }
    // ---- Daily reminders ----
    suspend fun saveNightReminderEnabled(enabled: Boolean) {
        context.uiDataStore.edit { p ->
            p[NIGHT_REMINDER_ENABLED] = enabled
            if (!enabled) DailyReminderKind.NIGHT.forEach { p.remove(muteKey(it)) } // fresh start when re-enabled
        }
    }
    suspend fun saveNightReminderBuy(on: Boolean) { context.uiDataStore.edit { it[NIGHT_REMINDER_BUY] = on } }
    suspend fun saveNightReminderReserved(on: Boolean) { context.uiDataStore.edit { it[NIGHT_REMINDER_RESERVED] = on } }
    suspend fun saveDayReminderEnabled(enabled: Boolean) {
        context.uiDataStore.edit { p ->
            p[DAY_REMINDER_ENABLED] = enabled
            if (!enabled) DailyReminderKind.DAY.forEach { p.remove(muteKey(it)) }
        }
    }
    suspend fun saveDayReminderBuy(on: Boolean) { context.uiDataStore.edit { it[DAY_REMINDER_BUY] = on } }
    suspend fun saveDayReminderReserved(on: Boolean) { context.uiDataStore.edit { it[DAY_REMINDER_RESERVED] = on } }
    suspend fun saveExcludeWeekend(on: Boolean) { context.uiDataStore.edit { it[EXCLUDE_WEEKEND] = on } }

    /**
     * Sets "muted until" for [kinds] in one atomic edit (the settings screen and the
     * notification buttons both write here, which is what keeps them in sync).
     * [epochDay] <= 0 clears the mute. With [onlyExtend] an existing longer mute is kept.
     */
    suspend fun saveDailyMutedUntil(kinds: Collection<DailyReminderKind>, epochDay: Long, onlyExtend: Boolean = false) {
        context.uiDataStore.edit { p ->
            for (kind in kinds) {
                val key = muteKey(kind)
                val value = if (onlyExtend) maxOf(p[key] ?: 0L, epochDay) else epochDay
                if (value > 0) p[key] = value else p.remove(key)
            }
        }
    }

    // -----------------------------------------------------------------------
    // RESET TO DEFAULTS (Preserves credentials, clears UI prefs)
    // -----------------------------------------------------------------------

    suspend fun resetToDefaults() {
        context.uiDataStore.edit { prefs ->
            prefs.remove(ANIMATION_TYPE)
            prefs.remove(BOUNCINESS)
            prefs.remove(CREDIT_TRANSITION)
            prefs.remove(THEME_MODE)
            prefs.remove(PURE_BLACK)
            prefs.remove(COLOR_SCHEME)
            prefs.remove(WELCOME_NAME_ENABLED)
            prefs.remove(DISABLE_ALL_ANIMATIONS)
            prefs.remove(PERSIAN_FONT)
            prefs.remove(AUTO_SEARCH_INTERVAL)
            prefs.remove(WHEEL_3D)
            prefs.remove(AUTO_UPDATE)
            prefs.remove(RUN_IN_BACKGROUND)
            prefs.remove(LIVE_NOTIFICATIONS)
            prefs.remove(SETUP_PROMPT_DONE)
            prefs.remove(FOOD_FOUND_SOUND)
            prefs.remove(WEEK_REMINDER_ENABLED)
            prefs.remove(WEEK_REMINDER_DAY)
            prefs.remove(WEEK_REMINDER_HOUR)
            prefs.remove(WEEK_REMINDER_MINUTE)
            prefs.remove(WEEK_REMINDER_SKIP_NEXT)
            prefs.remove(WEEK_REMINDER_MUTED_UNTIL)
            DAILY_REMINDER_KEYS.forEach { prefs.remove(it) }
            // Intentionally NOT removing HAPTIC_ENABLED so the master switch remains accessible
        }
    }

    // -----------------------------------------------------------------------
    // PER-SECTION RESETS (long-press on the Settings reset button)
    //
    // Each one only touches the keys owned by that settings sub-menu, so the
    // options stay independent of each other and of the full reset above.
    // Like resetToDefaults(), none of them touch credentials or HAPTIC_ENABLED
    // (the haptic master switch lives on the main Settings page, not a sub-menu).
    // AUTO_SEARCH_INTERVAL belongs to the Buy Food screen, not a settings
    // sub-menu, so it is only cleared by the full reset.
    // -----------------------------------------------------------------------

    /** Theme & Color sub-menu: theme mode, OLED pure black, palette, Persian font. */
    suspend fun resetThemeSettings() {
        context.uiDataStore.edit { prefs ->
            prefs.remove(THEME_MODE)
            prefs.remove(PURE_BLACK)
            prefs.remove(COLOR_SCHEME)
            prefs.remove(PERSIAN_FONT)
        }
    }

    /** Notifications sub-menu: background run, live notifications, setup prompt, food-found sound, weekly reminder, daily reminders. */
    suspend fun resetNotificationSettings() {
        context.uiDataStore.edit { prefs ->
            prefs.remove(RUN_IN_BACKGROUND)
            prefs.remove(LIVE_NOTIFICATIONS)
            prefs.remove(SETUP_PROMPT_DONE)
            prefs.remove(FOOD_FOUND_SOUND)
            prefs.remove(WEEK_REMINDER_ENABLED)
            prefs.remove(WEEK_REMINDER_DAY)
            prefs.remove(WEEK_REMINDER_HOUR)
            prefs.remove(WEEK_REMINDER_MINUTE)
            prefs.remove(WEEK_REMINDER_SKIP_NEXT)
            prefs.remove(WEEK_REMINDER_MUTED_UNTIL)
            DAILY_REMINDER_KEYS.forEach { prefs.remove(it) }
        }
    }

    /** Animations sub-menu: welcome name, animation type, bounciness, credit transition, 3D wheels. */
    suspend fun resetAnimationSettings() {
        context.uiDataStore.edit { prefs ->
            prefs.remove(ANIMATION_TYPE)
            prefs.remove(BOUNCINESS)
            prefs.remove(CREDIT_TRANSITION)
            prefs.remove(WELCOME_NAME_ENABLED)
            prefs.remove(DISABLE_ALL_ANIMATIONS)
            prefs.remove(WHEEL_3D)
        }
    }

    /** Releases & Issues sub-menu: automatic update checking. */
    suspend fun resetUpdateSettings() {
        context.uiDataStore.edit { prefs ->
            prefs.remove(AUTO_UPDATE)
        }
    }
}
