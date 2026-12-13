package ir.mums.stufood.data.history

import ir.mums.stufood.util.FoodMatcher

/*
 * Plain data classes for the local food history. No Android types in here.
 *
 * Two families:
 *  - the *Snapshot classes are what a screen hands to the store ("this is what the menu
 *    shows right now"). The store decides what to save.
 *  - the Food* classes are what comes back out of the database.
 */

/** Where one saved meal stands. Stored by [name], so never rename a constant. */
enum class FoodState(val label: String) {
    /** The food was picked up ("دریافت کرده"). */
    RECEIVED("دریافت کرده"),
    /** The day is over and the food was not picked up ("دریافت نکرده"). */
    NOT_RECEIVED("دریافت نکرده"),
    /** Reserved, and nothing has been decided about it yet. */
    RESERVED("رزرو شده"),
    /** Offered for exchange, waiting for someone to take it ("در انتظار تبادل"). */
    ON_SALE("در انتظار تبادل");

    companion object {
        fun fromStored(value: String?): FoodState = entries.firstOrNull { it.name == value } ?: RESERVED
    }
}

/**
 * True for the week summary's "nothing reserved" placeholder ("رزرو نشده", "غذایی رزرو
 * نشده است", with or without ZWNJ / extra spaces / Arabic yeh). The site sends this text
 * as the DietName of a day with NO reservation — it is not a food, and must never be
 * stored or counted as a reserved meal.
 */
fun isNotReservedLabel(raw: String): Boolean {
    val compact = FoodMatcher.normalize(raw).replace(" ", "")
    return compact.contains("رزرونشده")
}

/** A student the history is kept for. */
data class FoodHistoryUser(
    val id: String,
    val name: String?,
    /** Last credit seen, already formatted ("1,209,000T"). */
    val credit: String?,
    val updatedAt: Long
)

/** One saved meal: one food on one date for one meal slot (lunch, dinner...). */
data class FoodHistoryEntry(
    val userId: String,
    /** Normalised meal name; the stable key the same meal is matched by across screens. */
    val mealKey: String,
    val mealName: String,
    /** The reservation menu's meal id; 0 while the row only came from Buy Food. */
    val mealId: Int,
    /** Jalali "1405/09/21". Sorts correctly as text. */
    val date: String,
    val dayName: String,
    val foodId: Int,
    val foodName: String,
    val selfName: String?,
    val priceRial: Long?,
    val state: FoodState,
    /** The site's own header class for the day ("RecivedFood", ...). Kept raw for later statistics. */
    val headerClass: String?,
    val received: Boolean,
    val onSale: Boolean,
    /**
     * True while the row only exists because the food was bought on the Buy Food page and
     * the reservation menu has not shown it yet. Cleared (set to false) the first time the
     * reservation menu shows this date.
     */
    val fromBuyFood: Boolean,
    val firstSeenAt: Long,
    val seenAt: Long
)

/** Everything the history screen needs, read in one go. */
data class FoodHistoryData(
    val user: FoodHistoryUser?,
    /** Newest date first. */
    val entries: List<FoodHistoryEntry>
)

/** What the reservation menu shows for one day of the loaded week. */
data class HistoryDaySnapshot(
    val date: String,
    val dayName: String,
    val isPast: Boolean,
    /** Null = nothing is reserved on this day. */
    val foodName: String?,
    val foodId: Int,
    val selfName: String?,
    val priceRial: Long?,
    val headerClass: String?,
    val received: Boolean,
    val onSale: Boolean
)

/**
 * The reservation menu as it was last seen. [days] may be empty: the snapshot then only
 * refreshes the student's name and credit.
 */
data class HistorySnapshot(
    /** The page's own student label: full name followed by the student number. */
    val studentLabel: String?,
    val credit: String?,
    /** The reservation menu's meal id (0 when unknown). */
    val mealId: Int,
    val mealName: String,
    val days: List<HistoryDaySnapshot>
)