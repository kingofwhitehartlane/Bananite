package ir.mums.stufood.data.legacy

data class ReservationPage(
    val fieldSnapshot: Map<String, String>,
    val mealOptions: List<Pair<String, String>>,
    /** "0" means the placeholder ("انتخاب نمایید") is selected — i.e. nothing chosen. */
    val selectedMeal: String,
    /** Pre-formatted balance, e.g. "1,251,000T" — null if it couldn't be found. */
    val creditToman: String?,
    val today: ButtonState,
    val nextWeek: ButtonState,
    val lastWeek: ButtonState,
    val days: List<DayInfo>,
    /** Non-null only while the food-exchange modal is showing in this response. */
    val exchangeDialog: ExchangeDialogData?
)

/** exists = the button is present in the DOM at all; isUsable = present AND not disabled. */
data class ButtonState(val exists: Boolean, val isUsable: Boolean)

enum class DayStatus {
    /** Cafeteria hasn't been picked yet for this day. */
    SELECT_CAFETERIA,
    /** Cafeteria picked; pick a diet to reserve. */
    SELECT_DIET,
    /** A diet is reserved and (usually) still changeable / cancellable / exchangeable. */
    RESERVED,
    /** Past day, food was picked up. */
    RECEIVED,
    /** Past day, a reservation existed but food wasn't picked up. */
    NOT_RECEIVED,
    /** Past (or otherwise closed) day with no reservation at all. */
    NOT_RESERVED,
    /** Not allowed to reserve food for this day. */
    NOT_ALLOWED,
    /** Future day whose menu hasn't been published yet. */
    NO_FOOD_DEFINED,
    UNKNOWN
}

data class DietOption(
    /** Full ASP.NET field name of this radio — send it back with value "rdoDiet" to select it. */
    val fieldName: String,
    /** Food name only — calories are intentionally dropped. */
    val label: String,
    val priceRial: Long?,
    /** Pre-formatted Toman price, e.g. "16,000T" — null if it couldn't be parsed. */
    val priceToman: String?,
    val checked: Boolean,
    val disabled: Boolean,
    /** Non-null (and usable) only when this checked option can currently be cancelled outright. */
    val cancelFieldName: String?,
    /** Non-null only when this checked option can currently be offered for exchange ("درخواست تبادل با دانشجویان"). */
    val exchangeFieldName: String? = null,
    /** Non-null only when an exchange request is already pending for this checked option. */
    val cancelExchangeFieldName: String? = null,
    /** The button's "attre" attribute, e.g. "23621;3". */
    val exchangeFoodId: String? = null
) {
    /** True once an exchange offer has been placed for this option. */
    val exchangePending: Boolean get() = cancelExchangeFieldName != null
}

/** Snapshot of the "تبادل غذا" (food exchange) modal, when it's showing. */
data class ExchangeDialogData(
    /** e.g. "تبادل غذا" -> "1", "تعویض غذا" -> "2", "تعویض غذا با سایرین" -> "3". */
    val exchangeTypes: List<Pair<String, String>>,
    val selectedExchangeType: String,
    val selfOptions: List<Pair<String, String>>,
    val selectedSelf: String?,
    val foodOptions: List<Pair<String, String>>,
    val selectedFood: String?,
    /** True when the cafeteria/food dropdowns should be shown ("تعویض غذا" flow). */
    val showChangeFoodFields: Boolean,
    /** True when the destination-student search should be shown ("تعویض غذا با سایرین" flow). */
    val showStudentSearchFields: Boolean,
    val studentNumber: String?,
    /** Result label once a destination student has been found, if any. */
    val destStudentLabel: String?
)

/**
 * Carries all the parameters the server needs to process an exchange-related
 * postback (student search or confirm). On the real site, the JS `btnExchangeFood()`
 * function populates the hidden fields (`hdnSelectFood`, `hdnSelectedSelfForExchange`,
 * `hdnSelectedFoodForExchange`) from the modal's UI controls right before submitting.
 * We mirror that here.
 */
data class ExchangeRequest(
    /** The "attre" value from btnSellFood, e.g. "23621;3". Goes into hdnSelectFood. */
    val foodId: String,
    /** Selected radio value: "1" (تبادل), "2" (تعویض), "3" (تعویض با سایرین). Goes into rbList. */
    val exchangeType: String,
    /** For type "2": selected cafeteria value. Goes into hdnSelectedSelfForExchange. */
    val selectedSelf: String = "0",
    /** For type "2": selected food value. Goes into hdnSelectedFoodForExchange. */
    val selectedFood: String = "0",
    /** For type "3": destination student number. Goes into txtSearchStuNum. */
    val studentNumber: String = ""
)

data class DayInfo(
    val index: Int,
    /** e.g. "1405/05/19 - دوشنبه" */
    val dateLabel: String,
    /** Raw status message from the page, if any (parentheses stripped). */
    val message: String?,
    /** Human label derived from the header's CSS status class, if recognized. */
    val statusBadge: String?,
    val status: DayStatus,
    /** Informational label shown for read-only / locked days (no select present). */
    val selfLabel: String?,
    val cafeteriaFieldName: String?,
    val cafeteriaOptions: List<Pair<String, String>>,
    val selectedCafeteria: String?,
    val dietOptions: List<DietOption>,
    val commentFieldName: String?,
    /** Text from lblDaySeals_<N> — only present on "DaySeal" (روز فروش) days. */
    val daySealText: String? = null
) {
    val canPickCafeteria: Boolean get() = status == DayStatus.SELECT_CAFETERIA && cafeteriaFieldName != null
    val canPickDiet: Boolean get() = status == DayStatus.SELECT_DIET || status == DayStatus.RESERVED
    val reservedOption: DietOption? get() = dietOptions.firstOrNull { it.checked }
    val isReadOnly: Boolean get() = status == DayStatus.RECEIVED || status == DayStatus.NOT_RECEIVED ||
        status == DayStatus.NOT_RESERVED || status == DayStatus.NOT_ALLOWED
    /** True when the reserved diet is locked (deadline passed) but the day itself is still active. */
    val dietLocked: Boolean get() = status == DayStatus.RESERVED && reservedOption?.disabled == true
}

data class DayFood(val name: String, val priceRial: Long?, val priceToman: String?)
data class DayFoodsResult(
    val foods: List<DayFood>,
    val problem: String? = null,
    /** Non-null when the day is already reserved: the reserved food's name. Nothing was changed. */
    val reservedFood: String? = null,
    /** The self whose menu was read (may be the fallback, not [preferredSelf]). */
    val selfUsed: String? = null
)
