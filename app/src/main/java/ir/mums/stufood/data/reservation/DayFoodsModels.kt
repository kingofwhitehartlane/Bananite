package ir.mums.stufood.data.reservation

/** One food offered on a day, as the buy-food auto-search needs it. */
data class DayFood(val name: String, val priceRial: Long?, val priceToman: String?)

data class DayFoodsResult(
    val foods: List<DayFood>,
    val problem: String? = null,
    /** Non-null when the day is already reserved: the reserved food's name. Nothing was changed. */
    val reservedFood: String? = null,
    /** The self whose menu was read (may be the fallback, not the preferred one). */
    val selfUsed: String? = null
)
