package ir.mums.stufood.data.history

/** One reserved meal, as the reminders show it. */
data class ReservedMeal(val mealName: String, val foodName: String, val selfName: String?)

/** What the local food history knows about one day, for the reminders. */
sealed interface ReminderDayStatus {
    /** Nothing to go on (no tracked student, or the history is empty): reminders stay quiet. */
    data object NoData : ReminderDayStatus

    /** The history has no meal at all for this day: the day counts as "not reserved". */
    data object NotReserved : ReminderDayStatus

    /** Meals exist but none is waiting to be eaten (already received, or put up for exchange). */
    data object NothingPending : ReminderDayStatus

    data class Reserved(val meals: List<ReservedMeal>) : ReminderDayStatus
}
