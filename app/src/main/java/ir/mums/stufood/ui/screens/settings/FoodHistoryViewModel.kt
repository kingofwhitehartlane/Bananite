package ir.mums.stufood.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ir.mums.stufood.BananiteApp
import ir.mums.stufood.data.UserPrefs
import ir.mums.stufood.data.history.FoodHistoryData
import ir.mums.stufood.data.history.FoodHistoryEntry
import ir.mums.stufood.data.history.FoodHistoryStore
import ir.mums.stufood.data.history.FoodHistoryUser
import ir.mums.stufood.data.history.FoodState
import ir.mums.stufood.util.JalaliCalendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One meal slot in the dropdown. */
data class HistoryMeal(val key: String, val name: String)

/** One Jalali month of the table. */
data class HistoryMonth(val key: String, val title: String, val rows: List<FoodHistoryEntry>)

data class HistoryStats(val total: Int, val received: Int, val missed: Int)

sealed interface HistoryUi {
    object Loading : HistoryUi
    object Empty : HistoryUi
    data class Content(
        val user: FoodHistoryUser?,
        val meals: List<HistoryMeal>,
        val selectedMeal: String,
        val months: List<HistoryMonth>,
        val stats: HistoryStats
    ) : HistoryUi
}

/**
 * Loads the stored history and shapes it for the screen: which meals exist, the selected
 * meal's rows grouped by month, and a few totals. The database read and the grouping both
 * happen off the main thread, and the screen reloads on its own whenever the store changes.
 *
 * Also owns the "Food history ID" setting (the card at the bottom of the screen) and the
 * animation preferences the collapsing profile header follows — the same ones the
 * reservation menus use.
 */
class FoodHistoryViewModel(
    private val store: FoodHistoryStore = BananiteApp.instance.foodHistory,
    private val prefs: UserPrefs = BananiteApp.instance.userPrefs
) : ViewModel() {

    private val data = MutableStateFlow<FoodHistoryData?>(null)
    private val chosenMeal = MutableStateFlow<String?>(null)

    val hapticFeedbackEnabled: StateFlow<Boolean> =
        prefs.hapticFeedbackEnabled.stateIn(viewModelScope, SharingStarted.Lazily, true)

    private val disableAllAnimations: StateFlow<Boolean> =
        prefs.disableAllAnimations.stateIn(viewModelScope, SharingStarted.Lazily, false)

    val animationsEnabled: StateFlow<Boolean> =
        disableAllAnimations.map { !it }.stateIn(viewModelScope, SharingStarted.Lazily, true)

    /** Same bounciness the reservation screens use (drives the header's settle spring). */
    val bounciness: StateFlow<String> =
        prefs.bounciness.stateIn(viewModelScope, SharingStarted.Lazily, "medium")

    private val creditTransitionType: StateFlow<String> =
        prefs.creditTransitionType.stateIn(viewModelScope, SharingStarted.Lazily, "fade")

    /** "fade" or "morph" for the profile card -> name pill, with the global disable override. */
    val effectiveCreditTransitionType: StateFlow<String> =
        combine(creditTransitionType, disableAllAnimations) { c, d -> if (d) "fade" else c }
            .stateIn(viewModelScope, SharingStarted.Lazily, "fade")

    // ---- Food history ID (bottom card) ----

    /** The custom student id the history is saved for. Empty = follow the saved login. */
    val historyCustomUserId: StateFlow<String> =
        prefs.historyCustomUserId.stateIn(viewModelScope, SharingStarted.Lazily, "")

    /** The remembered login's student id, for the card's "Following the saved login" line. */
    val savedLoginId: StateFlow<String> =
        prefs.username.map { FoodHistoryStore.normalizeId(it) }
            .stateIn(viewModelScope, SharingStarted.Lazily, "")

    fun setHistoryCustomUserId(id: String) {
        viewModelScope.launch { prefs.saveHistoryCustomUserId(id) }
    }

    init {
        viewModelScope.launch {
            // Reload whenever something was saved or the tracked student changed.
            combine(store.revision, store.trackedUserId) { _, id -> id }
                .collect { id -> data.value = store.load(id) }
        }
    }

    val ui: StateFlow<HistoryUi> = combine(data, chosenMeal) { loaded, chosen -> shape(loaded, chosen) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, HistoryUi.Loading)

    fun selectMeal(key: String) { chosenMeal.value = key }

    private fun shape(loaded: FoodHistoryData?, chosen: String?): HistoryUi {
        if (loaded == null) return HistoryUi.Loading
        if (loaded.entries.isEmpty()) return HistoryUi.Empty

        // Meals in the site's own order (breakfast, lunch, dinner); rows that only came from
        // Buy Food have no id yet and go last.
        val meals = loaded.entries.groupBy { it.mealKey }.map { (key, rows) ->
            Triple(HistoryMeal(key, rows.first().mealName), rows.maxOf { it.mealId }, rows.size)
        }.sortedWith(compareBy({ if (it.second == 0) Int.MAX_VALUE else it.second }, { it.first.name }))
            .map { it.first }

        // Lunch is what people reserve most, so it is the default, like on the reservation screen.
        val selected = meals.firstOrNull { it.key == chosen }
            ?: meals.firstOrNull { it.name.contains("ناهار") }
            ?: meals.first()

        val rows = loaded.entries.filter { it.mealKey == selected.key }   // already newest first
        val months = rows.groupBy { it.date.take(7) }.map { (key, monthRows) ->
            HistoryMonth(key, monthTitle(key), monthRows)
        }
        val stats = HistoryStats(
            total = rows.size,
            received = rows.count { it.state == FoodState.RECEIVED },
            missed = rows.count { it.state == FoodState.NOT_RECEIVED }
        )
        return HistoryUi.Content(loaded.user, meals, selected.key, months, stats)
    }

    /** "1405/07" -> "مهر 1405". */
    private fun monthTitle(key: String): String {
        val year = key.substringBefore('/')
        val month = key.substringAfter('/', "").toIntOrNull()
        val name = month?.let { JalaliCalendar.monthNames.getOrNull(it - 1) }
        return if (name != null) "$name $year" else key
    }
}