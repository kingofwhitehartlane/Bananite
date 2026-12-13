package ir.mums.stufood.ui.screens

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
 */
class FoodHistoryViewModel(
    private val store: FoodHistoryStore = BananiteApp.instance.foodHistory,
    prefs: UserPrefs = BananiteApp.instance.userPrefs
) : ViewModel() {

    private val data = MutableStateFlow<FoodHistoryData?>(null)
    private val chosenMeal = MutableStateFlow<String?>(null)

    val hapticFeedbackEnabled: StateFlow<Boolean> =
        prefs.hapticFeedbackEnabled.stateIn(viewModelScope, SharingStarted.Lazily, true)

    val animationsEnabled: StateFlow<Boolean> =
        prefs.disableAllAnimations.map { !it }.stateIn(viewModelScope, SharingStarted.Lazily, true)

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
