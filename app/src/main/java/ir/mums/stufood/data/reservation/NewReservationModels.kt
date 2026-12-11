package ir.mums.stufood.data.reservation

/*
 * Plain data classes for the NEW reservation menu (NewReserveFood.aspx).
 * They mirror what the site's JSON endpoints return, minus the fields the site's own
 * JavaScript never reads. No Android or networking types in here.
 */

/** One entry of a `<select>`-style list: a cafeteria ("self"), a sub-self, a subject... */
data class NewOption(val id: Int, val name: String)

/** A meal of the day (breakfast, lunch, ...), from the page's meal dropdown. */
data class NewMeal(val id: Int, val name: String)

/** The three kinds of food exchange the site offers (radio group `rbList`). */
data class NewExchangeType(val code: Int, val label: String) {
    companion object {
        const val SWAP_WITH_POOL = 1   // "تبادل غذا"
        const val SWAP_FOR_FOOD = 2    // "تعویض غذا"
        const val SWAP_WITH_STUDENT = 3 // "تعویض غذا با سایرین"

        /** Used only if the page's own radio group cannot be read. */
        val DEFAULTS = listOf(
            NewExchangeType(SWAP_WITH_POOL, "تبادل غذا"),
            NewExchangeType(SWAP_FOR_FOOD, "تعویض غذا"),
            NewExchangeType(SWAP_WITH_STUDENT, "تعویض غذا با سایرین")
        )
    }
}

/** Everything the (static) HTML page tells us before any JSON call is made. */
data class NewReservationShell(
    val meals: List<NewMeal>,
    /** Label next to the student photo: full name followed by the student number. */
    val studentLabel: String?,
    /** Pre-formatted balance, e.g. "1,209,000T". Null if it could not be found. */
    val creditToman: String?,
    /** Subjects offered in the "ثبت نظر" (comment) dialog. */
    val commentSubjects: List<NewOption>,
    val exchangeTypes: List<NewExchangeType>
)

/** One food offered (or reserved) on a day. */
data class NewFood(
    val id: Int,
    /** Id of the actual reservation; > 0 only for the food that is reserved right now. */
    val bsid: Long,
    val selfId: Int,
    val subSelfId: Int,
    /** Opaque token the server expects back when reserving / cancelling this food. */
    val hashId: String,
    /** Food name only: no calories, no "<br/>" markup. */
    val name: String,
    val priceRial: Long?,
    val selected: Boolean,
    /** The reserved food was already picked up. */
    val received: Boolean,
    val allowSell: Boolean,
    val cancelSell: Boolean
) {
    val isReservation: Boolean get() = selected && bsid > 0
}

/** The status colour/label the site puts on a day's header (its CSS class). */
enum class NewDayHeader(val cssClass: String, val label: String) {
    RECEIVED("RecivedFood", "دریافت کرده"),
    NOT_RECEIVED("NotRecivedFood", "دریافت نکرده"),
    DAY_SALE("DaySale", "روز فروش"),
    CAN_CHANGE("ChangeFood", "امکان تغییر/رزرو غذا"),
    ONLINE_DAY_SALE("OnlineDaySaleReserve", "روزفروش آنلاین"),
    NO_RESERVE("NoReserve", "مهلت رزرو گذشته است"),
    NO_CHANGE("NoFoodChange", "عدم امکان تغییر غذا"),
    ONLINE_DAY_SALE_WAITING("OnlineDaySaleWaitingReserve", "در لیست انتظار تایید روزفروش");

    companion object {
        fun fromCss(css: String): NewDayHeader? = values().firstOrNull { it.cssClass == css.trim() }
    }
}

/** One day of the week as returned by `GetWeekData`. */
data class NewDay(
    /** 0 = Saturday ... 6 = Friday. */
    val dayIndex: Int,
    /** Jalali date, e.g. "1405/09/21" — also the key the other endpoints use. */
    val date: String,
    val dayName: String,
    /** Free text the site shows next to the date (often empty). */
    val foodStatus: String,
    val selfId: Int,
    val subSelfId: Int,
    val hasSubSelf: Boolean,
    val reservedFoodId: Int,
    val canReserve: Boolean,
    val canCancel: Boolean,
    val canChangeSelf: Boolean,
    val canGetDaySale: Boolean,
    val allowDelivery: Boolean,
    val allowNotDelivery: Boolean,
    /** Non-blank when this day is a "day sale": the text replaces the food list. */
    val daySale: String,
    val isPast: Boolean,
    val hasSurvey: Boolean,
    val header: NewDayHeader?,
    val selfOptions: List<NewOption>,
    /** Foods for every cafeteria; used as-is for past days (the site does the same). */
    val foods: List<NewFood>
) {
    val hasReservation: Boolean get() = reservedFoodId > 0
    val hasDaySale: Boolean get() = daySale.isNotBlank()

    /** The reservation id of the food reserved on this day, or 0. */
    val reservedBsid: Long
        get() = foods.firstOrNull { it.id == reservedFoodId && it.selfId == selfId && it.bsid > 0 }?.bsid
            ?: foods.firstOrNull { it.isReservation }?.bsid
            ?: 0L
}

data class NewSubSelfOptions(val hasSubSelf: Boolean, val options: List<NewOption>)

/** One line of the "خلاصه رزروهای هفته" card. */
data class NewWeekSummaryItem(
    val date: String,
    val dayName: String,
    val dietName: String,
    val selfName: String?
)

/** The `{success, message}` envelope every state-changing endpoint answers with. */
data class NewActionResult(val success: Boolean, val message: String?)

/** Answer of the "search destination student" step of an exchange. */
data class NewStudentSearchResult(val message: String, val color: String?)

/** Everything `SellFoodRequest` needs. [destSelfId]/[foodForExchangeId] are only used by type 2. */
data class NewSellRequest(
    val bsid: Long,
    val foodId: String,
    val hashId: String,
    val type: Int,
    val destSelfId: Int = 0,
    val foodForExchangeId: Int = 0,
    val targetStudentNumber: String = ""
)
