package ir.mums.stufood.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.security.GeneralSecurityException
import ir.mums.stufood.ui.theme.DEFAULT_PERSIAN_FONT_ID
import ir.mums.stufood.service.DailyReminders

// 1. Standard DataStore for NON-SENSITIVE UI/Animation settings
private val Context.uiDataStore: DataStore<Preferences> by preferencesDataStore(name = "ui_prefs")

private inline fun <reified T : Any> Preferences.safe(key: Preferences.Key<T>): T? =
    (this[key] as Any?) as? T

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

        private val BACKUP_KEYS: Map<String, Preferences.Key<*>> by lazy {
            listOf<Preferences.Key<*>>(
                ANIMATION_TYPE, BOUNCINESS, CREDIT_TRANSITION, THEME_MODE, PURE_BLACK, COLOR_SCHEME,
                WELCOME_NAME_ENABLED, DISABLE_ALL_ANIMATIONS, HAPTIC_ENABLED, AUTO_SEARCH_INTERVAL,
                WHEEL_3D, AUTO_UPDATE, PERSIAN_FONT, RUN_IN_BACKGROUND, LIVE_NOTIFICATIONS,
                FOOD_FOUND_SOUND, WEEK_REMINDER_ENABLED, WEEK_REMINDER_DAY, WEEK_REMINDER_HOUR,
                WEEK_REMINDER_MINUTE, NIGHT_REMINDER_ENABLED, NIGHT_REMINDER_BUY, NIGHT_REMINDER_RESERVED,
                DAY_REMINDER_ENABLED, DAY_REMINDER_BUY, DAY_REMINDER_RESERVED, EXCLUDE_WEEKEND,
                AHEAD_REMINDER_ENABLED, LOW_CREDIT_ENABLED, MUTE_ALL, NOTIFY_PURCHASE_WHEN_MUTED
            ).associateBy { it.name }
        }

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

        // Notifications -> "Reserve ahead" reminder (2 days before an unreserved day). Default OFF.
        private val AHEAD_REMINDER_ENABLED = booleanPreferencesKey("ahead_reminder_enabled")

        // Notifications -> Mute all, and the timed "Mute reminders" (epoch ms, absent = not muted).
        private val MUTE_ALL = booleanPreferencesKey("mute_all_notifications")
        private val REMINDERS_MUTED_UNTIL = longPreferencesKey("all_reminders_muted_until")
        // Buy food -> exception to Mute all for successful purchases. Default OFF.
        private val NOTIFY_PURCHASE_WHEN_MUTED = booleanPreferencesKey("notify_purchase_when_muted")

        // Notifications -> Low credit. Default ON.
        private val LOW_CREDIT_ENABLED = booleanPreferencesKey("low_credit_enabled")

        /** "Muted until" per reminder kind: an epoch day (exclusive). Absent = not muted. */
        private fun muteKey(kind: DailyReminderKind) = longPreferencesKey("daily_mute_until_${kind.id}")

        /** One-day "Remind me tomorrow" override per kind: the epoch day it applies to. Absent = none. */
        private fun remindOnceKey(kind: DailyReminderKind) = longPreferencesKey("daily_remind_once_${kind.id}")

        /** Everything the daily reminders store, for the reset buttons. */
        private val DAILY_REMINDER_KEYS: List<Preferences.Key<*>> by lazy {
            listOf<Preferences.Key<*>>(
                NIGHT_REMINDER_ENABLED, NIGHT_REMINDER_BUY, NIGHT_REMINDER_RESERVED,
                DAY_REMINDER_ENABLED, DAY_REMINDER_BUY, DAY_REMINDER_RESERVED, EXCLUDE_WEEKEND,
                AHEAD_REMINDER_ENABLED
            ) + DailyReminderKind.entries.map { muteKey(it) } +
                DailyReminderKind.entries.map { remindOnceKey(it) }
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

    val persianFont: Flow<String> = context.uiDataStore.data.map { it.safe(PERSIAN_FONT) ?: DEFAULT_PERSIAN_FONT_ID }

    /** Student id the food history is saved for. Empty = follow the saved login. */
    val historyCustomUserId: Flow<String> =
        context.uiDataStore.data.map { it.safe(HISTORY_CUSTOM_USER_ID) ?: "" }

    // -----------------------------------------------------------------------
    // NON-SENSITIVE UI SETTINGS (Standard DataStore)
    // -----------------------------------------------------------------------

    val animationType: Flow<String> = context.uiDataStore.data.map { it.safe(ANIMATION_TYPE) ?: "smooth" }
    val bounciness: Flow<String> = context.uiDataStore.data.map { it.safe(BOUNCINESS) ?: "medium" }
    val creditTransitionType: Flow<String> = context.uiDataStore.data.map { it.safe(CREDIT_TRANSITION) ?: "fade" }
    val themeMode: Flow<String> = context.uiDataStore.data.map { it.safe(THEME_MODE) ?: "system" }
    val pureBlack: Flow<Boolean> = context.uiDataStore.data.map { it.safe(PURE_BLACK) ?: false }
    val colorScheme: Flow<String> = context.uiDataStore.data.map { it.safe(COLOR_SCHEME) ?: "dynamic" }
    val welcomeNameEnabled: Flow<Boolean> = context.uiDataStore.data.map { it.safe(WELCOME_NAME_ENABLED) ?: true }
    val disableAllAnimations: Flow<Boolean> = context.uiDataStore.data.map { it.safe(DISABLE_ALL_ANIMATIONS) ?: false }
    val hapticFeedbackEnabled: Flow<Boolean> = context.uiDataStore.data.map { it.safe(HAPTIC_ENABLED) ?: true }
    val wheel3dEnabled: Flow<Boolean> = context.uiDataStore.data.map { it.safe(WHEEL_3D) ?: true }
    val autoUpdateEnabled: Flow<Boolean> = context.uiDataStore.data.map { it.safe(AUTO_UPDATE) ?: true }

    /** Keep auto-search alive with the screen off / app in the background (foreground service). */
    val runInBackground: Flow<Boolean> = context.uiDataStore.data.map { it.safe(RUN_IN_BACKGROUND) ?: false }

    /** Live status notification (Android 16 Live Updates: lock screen, status chip, Now Bar, Super Island). */
    val liveNotifications: Flow<Boolean> = context.uiDataStore.data.map { it.safe(LIVE_NOTIFICATIONS) ?: false }

    /** Play the phone's notification sound when a new food shows up (default ON, like before). */
    val foodFoundSound: Flow<Boolean> = context.uiDataStore.data.map { it.safe(FOOD_FOUND_SOUND) ?: true }

    /** Silences reminders, alerts and results. The food found sound has its own switch (default OFF). */
    val muteAll: Flow<Boolean> = context.uiDataStore.data.map { it.safe(MUTE_ALL) ?: false }
    /** While "Mute all" is on, still post the notification of a successful purchase (default OFF). */
    val notifyPurchaseWhenMuted: Flow<Boolean> =
        context.uiDataStore.data.map { it.safe(NOTIFY_PURCHASE_WHEN_MUTED) ?: false }
    /** Weekly, daily and reserve-ahead reminders are muted until this epoch ms. 0 = not muted. */
    val remindersMutedUntil: Flow<Long> =
        context.uiDataStore.data.map { it.safe(REMINDERS_MUTED_UNTIL) ?: 0L }

    /** True if a reminder due at [atMillis] must stay quiet. */
    suspend fun remindersSilenced(atMillis: Long): Boolean =
        muteAll.first() || atMillis < remindersMutedUntil.first()

    suspend fun saveMuteAll(on: Boolean) { context.uiDataStore.edit { it[MUTE_ALL] = on } }
    suspend fun saveNotifyPurchaseWhenMuted(on: Boolean) {
        context.uiDataStore.edit { it[NOTIFY_PURCHASE_WHEN_MUTED] = on }
    }
    suspend fun saveRemindersMutedUntil(millis: Long) {
        context.uiDataStore.edit {
            if (millis > 0) it[REMINDERS_MUTED_UNTIL] = millis
            else it.remove(REMINDERS_MUTED_UNTIL)
        }
    }

    /** Weekly "reserve the whole week" reminder (default ON). */
    val weekReminderEnabled: Flow<Boolean> = context.uiDataStore.data.map { it.safe(WEEK_REMINDER_ENABLED) ?: true }
    /** Day of the week, counted from Saturday (0) to Friday (6), same order as the Persian week. */
    val weekReminderDay: Flow<Int> =
        context.uiDataStore.data.map { it.safe(WEEK_REMINDER_DAY) ?: DEFAULT_WEEK_REMINDER_DAY }
    val weekReminderHour: Flow<Int> =
        context.uiDataStore.data.map { it.safe(WEEK_REMINDER_HOUR) ?: DEFAULT_WEEK_REMINDER_HOUR }
    val weekReminderMinute: Flow<Int> =
        context.uiDataStore.data.map { it.safe(WEEK_REMINDER_MINUTE) ?: DEFAULT_WEEK_REMINDER_MINUTE }
    /** The user tapped "Skip next week": the next scheduled reminder is swallowed once. */
    val weekReminderSkipNext: Flow<Boolean> = context.uiDataStore.data.map { it.safe(WEEK_REMINDER_SKIP_NEXT) ?: false }
    /** Weekly reminders are muted until this epoch ms. 0 = not muted. */
    val weekReminderMutedUntil: Flow<Long> =
        context.uiDataStore.data.map { it.safe(WEEK_REMINDER_MUTED_UNTIL) ?: 0L }

    // ---- Daily reminders ----
    val nightReminderEnabled: Flow<Boolean> = context.uiDataStore.data.map { it.safe(NIGHT_REMINDER_ENABLED) ?: true }
    val nightReminderBuy: Flow<Boolean> = context.uiDataStore.data.map { it.safe(NIGHT_REMINDER_BUY) ?: true }
    val nightReminderReserved: Flow<Boolean> = context.uiDataStore.data.map { it.safe(NIGHT_REMINDER_RESERVED) ?: true }
    val dayReminderEnabled: Flow<Boolean> = context.uiDataStore.data.map { it.safe(DAY_REMINDER_ENABLED) ?: false }
    val dayReminderBuy: Flow<Boolean> = context.uiDataStore.data.map { it.safe(DAY_REMINDER_BUY) ?: true }
    val dayReminderReserved: Flow<Boolean> = context.uiDataStore.data.map { it.safe(DAY_REMINDER_RESERVED) ?: true }
    val excludeWeekend: Flow<Boolean> = context.uiDataStore.data.map { it.safe(EXCLUDE_WEEKEND) ?: true }

    /** "Reserve ahead" reminder: 2 days before a day with no reservation (default OFF). */
    val aheadReminderEnabled: Flow<Boolean> = context.uiDataStore.data.map { it.safe(AHEAD_REMINDER_ENABLED) ?: false }

    /** Low-credit notification (default ON). */
    val lowCreditEnabled: Flow<Boolean> = context.uiDataStore.data.map { it.safe(LOW_CREDIT_ENABLED) ?: true }

    /** Epoch day the kind is muted until (exclusive); 0 = not muted. */
    fun dailyMutedUntil(kind: DailyReminderKind): Flow<Long> =
        context.uiDataStore.data.map { it.safe(muteKey(kind)) ?: 0L }

    /** Epoch day of a pending one-day "remind me tomorrow" override; 0 = none. */
    fun dailyRemindOnce(kind: DailyReminderKind): Flow<Long> =
        context.uiDataStore.data.map { it.safe(remindOnceKey(kind)) ?: 0L }

    val setupPromptDone: Flow<Boolean> = context.uiDataStore.data.map { it.safe(SETUP_PROMPT_DONE) ?: false }

    /** Buy Food auto-search interval (ms). Only the interval is saved — never the toggles. */
    val autoSearchIntervalMs: Flow<Long> =
        context.uiDataStore.data.map { it.safe(AUTO_SEARCH_INTERVAL) ?: DEFAULT_AUTO_SEARCH_INTERVAL_MS }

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
            else DailyReminderKind.DAY.forEach { p.remove(remindOnceKey(it)) }
        }
    }
    suspend fun saveDayReminderBuy(on: Boolean) {
        context.uiDataStore.edit { p ->
            p[DAY_REMINDER_BUY] = on
            if (on) p.remove(remindOnceKey(DailyReminderKind.DAY_BUY))
        }
    }
    suspend fun saveDayReminderReserved(on: Boolean) {
        context.uiDataStore.edit { p ->
            p[DAY_REMINDER_RESERVED] = on
            if (on) p.remove(remindOnceKey(DailyReminderKind.DAY_RESERVED))
        }
    }
    suspend fun saveLowCreditEnabled(on: Boolean) { context.uiDataStore.edit { it[LOW_CREDIT_ENABLED] = on } }
    suspend fun saveExcludeWeekend(on: Boolean) { context.uiDataStore.edit { it[EXCLUDE_WEEKEND] = on } }
    suspend fun saveAheadReminderEnabled(on: Boolean) { context.uiDataStore.edit { it[AHEAD_REMINDER_ENABLED] = on } }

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

    /** [epochDay] <= 0 clears the override. */
    suspend fun saveDailyRemindOnce(kind: DailyReminderKind, epochDay: Long) {
        context.uiDataStore.edit { p ->
            if (epochDay > 0) p[remindOnceKey(kind)] = epochDay else p.remove(remindOnceKey(kind))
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
            prefs.remove(LOW_CREDIT_ENABLED)
            prefs.remove(MUTE_ALL)
            prefs.remove(NOTIFY_PURCHASE_WHEN_MUTED)
            prefs.remove(REMINDERS_MUTED_UNTIL)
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
            prefs.remove(LOW_CREDIT_ENABLED)
            prefs.remove(MUTE_ALL)
            prefs.remove(NOTIFY_PURCHASE_WHEN_MUTED)
            prefs.remove(REMINDERS_MUTED_UNTIL)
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

    // -----------------------------------------------------------------------
    // IS A SECTION AT ITS DEFAULTS? (the check marks next to the per-section resets)
    //
    // A key that is absent or holds its default value counts as default. Keep each check
    // in step with the matching reset above and the getters' fallbacks.
    // -----------------------------------------------------------------------

    private inline fun <reified T : Any> Preferences.isAt(key: Preferences.Key<T>, default: T) =
        (safe(key) ?: default) == default

    val themeSettingsAreDefault: Flow<Boolean> = context.uiDataStore.data.map { p ->
        p.isAt(THEME_MODE, "system") && p.isAt(PURE_BLACK, false) &&
            p.isAt(COLOR_SCHEME, "dynamic") && p.isAt(PERSIAN_FONT, DEFAULT_PERSIAN_FONT_ID)
    }

    val animationSettingsAreDefault: Flow<Boolean> = context.uiDataStore.data.map { p ->
        p.isAt(ANIMATION_TYPE, "smooth") && p.isAt(BOUNCINESS, "medium") &&
            p.isAt(CREDIT_TRANSITION, "fade") && p.isAt(WELCOME_NAME_ENABLED, true) &&
            p.isAt(DISABLE_ALL_ANIMATIONS, false) && p.isAt(WHEEL_3D, true)
    }

    val updateSettingsAreDefault: Flow<Boolean> =
        context.uiDataStore.data.map { it.isAt(AUTO_UPDATE, true) }

    /**
     * SETUP_PROMPT_DONE is left out: it only records that a popup was answered. Mutes, "skip"
     * and "remind me tomorrow" count only while they still have an effect.
     */
    val notificationSettingsAreDefault: Flow<Boolean> = context.uiDataStore.data.map { p ->
        val today = DailyReminders.now().toLocalDate()
        p.isAt(LOW_CREDIT_ENABLED, true) && p.isAt(MUTE_ALL, false) &&
            p.isAt(NOTIFY_PURCHASE_WHEN_MUTED, false) &&
            (p.safe(REMINDERS_MUTED_UNTIL) ?: 0L) <= System.currentTimeMillis() &&
            p.isAt(RUN_IN_BACKGROUND, false) && p.isAt(LIVE_NOTIFICATIONS, false) &&
            p.isAt(FOOD_FOUND_SOUND, true) &&
            p.isAt(WEEK_REMINDER_ENABLED, true) &&
            p.isAt(WEEK_REMINDER_DAY, DEFAULT_WEEK_REMINDER_DAY) &&
            p.isAt(WEEK_REMINDER_HOUR, DEFAULT_WEEK_REMINDER_HOUR) &&
            p.isAt(WEEK_REMINDER_MINUTE, DEFAULT_WEEK_REMINDER_MINUTE) &&
            p.isAt(WEEK_REMINDER_SKIP_NEXT, false) &&
            (p.safe(WEEK_REMINDER_MUTED_UNTIL) ?: 0L) <= System.currentTimeMillis() &&
            p.isAt(NIGHT_REMINDER_ENABLED, true) && p.isAt(NIGHT_REMINDER_BUY, true) &&
            p.isAt(NIGHT_REMINDER_RESERVED, true) && p.isAt(DAY_REMINDER_ENABLED, false) &&
            p.isAt(DAY_REMINDER_BUY, true) && p.isAt(DAY_REMINDER_RESERVED, true) &&
            p.isAt(EXCLUDE_WEEKEND, true) && p.isAt(AHEAD_REMINDER_ENABLED, false) &&
            DailyReminderKind.entries.all { kind ->
                DailyReminders.daysLeft(kind, p.safe(muteKey(kind)) ?: 0L) == 0 &&
                    !DailyReminders.isOverrideUpcoming(kind, p.safe(remindOnceKey(kind)) ?: 0L)
            }
    }

    // -----------------------------------------------------------------------
    // BACKUP / RESTORE (Settings -> Data / Preference Management)
    //
    // Two independent sections, matching the backup options:
    //   settings  every UI setting in the DataStore, as {name: {"t": type, "v": value}}
    //   user      the remembered login (student ID + password) and the food-history ID
    // The history ID is data about the history, not a UI setting, so it travels with
    // the user section and is skipped by the settings export / import.
    // -----------------------------------------------------------------------

    /** Every stored UI setting. Unknown value types are skipped rather than failing the backup. */
    suspend fun exportSettings(): JSONObject {
        val out = JSONObject()
        context.uiDataStore.data.first().asMap().forEach { (key, value) ->
            if (key.name == HISTORY_CUSTOM_USER_ID.name) return@forEach
            val entry = JSONObject()
            when (value) {
                is String -> { entry.put("t", "s"); entry.put("v", value) }
                is Boolean -> { entry.put("t", "b"); entry.put("v", value) }
                is Int -> { entry.put("t", "i"); entry.put("v", value) }
                is Long -> { entry.put("t", "l"); entry.put("v", value) }
                is Float -> { entry.put("t", "f"); entry.put("v", value.toDouble()) }
                is Double -> { entry.put("t", "d"); entry.put("v", value) }
                is Set<*> -> {
                    entry.put("t", "ss")
                    entry.put("v", JSONArray(value.map { it.toString() }))
                }
                else -> return@forEach
            }
            out.put(key.name, entry)
        }
        return out
    }

    /**
     * Replaces the UI settings with the ones in [json]: anything the file does not mention goes
     * back to its default. The history ID is left alone. Entries that are malformed are skipped.
     * Returns how many settings were applied.
     */
    suspend fun importSettings(json: JSONObject): Int {
        var applied = 0
        context.uiDataStore.edit { p ->
            // Only remove keys that are actually settings
            BACKUP_KEYS.values.forEach { p.remove(it) }
            
            val names = json.keys()
            while (names.hasNext()) {
                val name = names.next()
                val key = BACKUP_KEYS[name] ?: continue // Skip unknown/transient keys
                val e = json.optJSONObject(name) ?: continue
                try {
                    when (e.optString("t")) {
                        "s" -> (key as? Preferences.Key<String>)?.let { p[it] = e.getString("v") }
                        "b" -> (key as? Preferences.Key<Boolean>)?.let { p[it] = e.getBoolean("v") }
                        "i" -> (key as? Preferences.Key<Int>)?.let { p[it] = e.getInt("v") }
                        "l" -> (key as? Preferences.Key<Long>)?.let { p[it] = e.getLong("v") }
                        "f" -> (key as? Preferences.Key<Float>)?.let { p[it] = e.getDouble("v").toFloat() }
                        "d" -> (key as? Preferences.Key<Double>)?.let { p[it] = e.getDouble("v") }
                        "ss" -> (key as? Preferences.Key<Set<String>>)?.let {
                            val a = e.getJSONArray("v")
                            p[it] = (0 until a.length()).map { i -> a.getString(i) }.toSet()
                        }
                        else -> continue
                    }
                    applied++
                } catch (_: JSONException) {
                    // A broken entry costs only itself.
                }
            }
        }
        return applied
    }

    /** The remembered login and the food-history ID. The password is included in plain text. */
    suspend fun exportUser(): JSONObject = JSONObject().apply {
        put("username", _username.value)
        put("password", _password.value)
        put("remember", _rememberMe.value)
        put("historyCustomUserId", context.uiDataStore.data.first()[HISTORY_CUSTOM_USER_ID] ?: "")
    }

    /** Replaces the remembered login and the food-history ID with the ones in [json]. */
    suspend fun importUser(json: JSONObject) {
        val user = json.optString("username", "")
        val pass = json.optString("password", "")
        val remember = json.optBoolean("remember", true)
        if (user.isBlank()) {
            clearCredentials()
        } else {
            securePrefs.edit().apply {
                putString(KEY_USERNAME, user)
                putString(KEY_PASSWORD, pass)
                putBoolean(KEY_REMEMBER, remember)
                apply()
            }
            _username.value = user
            _password.value = pass
            _rememberMe.value = remember
        }
        saveHistoryCustomUserId(json.optString("historyCustomUserId", ""))
    }
}
