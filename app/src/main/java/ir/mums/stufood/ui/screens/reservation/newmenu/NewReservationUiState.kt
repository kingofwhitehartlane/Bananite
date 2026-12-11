package ir.mums.stufood.ui.screens.reservation.newmenu

import ir.mums.stufood.data.reservation.NewDay
import ir.mums.stufood.data.reservation.NewExchangeType
import ir.mums.stufood.data.reservation.NewFood
import ir.mums.stufood.data.reservation.NewMeal
import ir.mums.stufood.data.reservation.NewOption
import ir.mums.stufood.data.reservation.NewWeekSummaryItem
import ir.mums.stufood.data.reservation.WeekMath
import java.time.LocalDate

enum class PagePhase { LOADING, READY, FAILED }

enum class WeekPhase { IDLE, LOADING, LOADED, FAILED }

/** Where a day's food list is at. */
enum class FoodsPhase { NEEDS_SELF, LOADING, LOADED, FAILED }

sealed interface SummaryState {
    object Loading : SummaryState
    object Failed : SummaryState
    data class Loaded(val items: List<NewWeekSummaryItem>) : SummaryState
}

/** A day as the screen shows it: the server's [day] plus what the user has picked since. */
data class NewDayUi(
    val day: NewDay,
    /** Currently picked cafeteria (0 = none). Starts as the server's, changes with the dropdown. */
    val selfId: Int,
    val subSelfId: Int,
    val subSelfOptions: List<NewOption> = emptyList(),
    val foods: List<NewFood> = emptyList(),
    val foodsPhase: FoodsPhase,
    val isToday: Boolean
) {
    val index: Int get() = day.dayIndex
    val canPickSelf: Boolean get() = !day.isPast && (day.canReserve || day.canChangeSelf)

    /** The reserved food among the loaded ones, if any. */
    val reservedFood: NewFood? get() = foods.firstOrNull { it.selected }
    val reservedBsid: Long get() = reservedFood?.bsid?.takeIf { it > 0 } ?: day.reservedBsid
}

data class NewReservationUiState(
    val phase: PagePhase = PagePhase.LOADING,
    val student: String? = null,
    val credit: String? = null,
    val meals: List<NewMeal> = emptyList(),
    val mealId: Int = 0,
    val weekStart: LocalDate = WeekMath.currentWeekStart(),
    val weekPhase: WeekPhase = WeekPhase.IDLE,
    val days: List<NewDayUi> = emptyList(),
    val summary: SummaryState = SummaryState.Loading,
    /** Days with a state-changing request in flight (reserve / cancel / deliver ...). */
    val busyDays: Set<Int> = emptySet(),
    val exchangeTypes: List<NewExchangeType> = NewExchangeType.DEFAULTS,
    val commentSubjects: List<NewOption> = emptyList()
) {
    val isCurrentWeek: Boolean get() = weekStart == WeekMath.currentWeekStart()
}

/** A destructive action waiting for the user's "yes". */
sealed interface PendingConfirmation {
    val dayIndex: Int

    data class CancelReservation(override val dayIndex: Int, val food: NewFood) : PendingConfirmation
    data class CancelExchange(override val dayIndex: Int, val food: NewFood) : PendingConfirmation
    data class Deliver(override val dayIndex: Int, val bsid: Long) : PendingConfirmation
    data class RejectDelivery(override val dayIndex: Int, val bsid: Long) : PendingConfirmation
}

data class CommentDraftState(
    val dayIndex: Int,
    val bsid: Long,
    val title: String = "",
    val subjectId: Int = 0,
    val text: String = "",
    val busy: Boolean = false,
    val error: String? = null
)

data class ExchangeDialogState(
    val dayIndex: Int,
    val date: String,
    val food: NewFood,
    val mealId: Int,
    val types: List<NewExchangeType>,
    val type: Int,
    val selfOptions: List<NewOption> = emptyList(),
    val selfId: Int = 0,
    val foodOptions: List<NewOption> = emptyList(),
    val foodChoiceId: Int = 0,
    val studentNumber: String = "",
    val searchMessage: String? = null,
    val searchColor: String? = null,
    val busy: Boolean = false,
    val error: String? = null
)
