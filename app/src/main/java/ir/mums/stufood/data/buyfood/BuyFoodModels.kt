package ir.mums.stufood.data.buyfood

/**
 * The postback the site performs when a row's "دریافت غذا" link is clicked:
 * `__EVENTTARGET = [target]`, `__EVENTARGUMENT = [argument]`.
 */
data class ReceiveAction(val target: String, val argument: String = "")

/** Row of grdFoods — foods you can receive. */
data class ExchangeableFood(
    val meal: String, val menu: String, val food: String, val self: String,
    val receive: ReceiveAction?
)

/** Row of grdAll — "لیست غذاهای در انتظار تبادل". */
data class WaitingFood(
    val date: String, val day: String, val meal: String,
    val food: String, val self: String, val stock: Int?
)

data class BuyFoodPage(
    val fieldSnapshot: Map<String, String>,
    val date: String,
    val mealOptions: List<Pair<String, String>>,
    val selectedMeal: String,
    val availableFoods: List<ExchangeableFood>,
    val waitingFoods: List<WaitingFood>,
    /** Text of the site's inline alert('...') in this response (purchase result, errors). */
    val message: String? = null
)
