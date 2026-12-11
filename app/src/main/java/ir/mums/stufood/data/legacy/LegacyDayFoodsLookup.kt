package ir.mums.stufood.data.legacy

import ir.mums.stufood.util.FoodMatcher
import ir.mums.stufood.util.JalaliCalendar
import ir.mums.stufood.util.JalaliDate

/**
 * Reads the foods offered on one date from the OLD reservation page. Used by the
 * buy-food auto-search, which needs a day's menu without touching any reservation.
 */
class LegacyDayFoodsLookup(private val api: LegacyReservationApi) {

    /**
     * The foods offered on [date] for the meal named [mealLabel], read from the reservation page.
     * Walks week by week to the date. The self matching [preferredSelf] is used; if there is
     * none, the first real self. Only READS: it never changes anything (never calls `selectDiet`). If the day already has a
     * reservation, nothing is changed and [DayFoodsResult.reservedFood] is returned instead.
     */
    suspend fun fetchDayFoods(date: JalaliDate, mealLabel: String, preferredSelf: String): DayFoodsResult {
        fun none(msg: String) = DayFoodsResult(emptyList(), problem = msg)
        var page = api.fetchReservationPage()

        // ---- meal ----
        val wantedMeal = FoodMatcher.normalize(mealLabel)
        val meals = page.mealOptions.filter { it.second != LegacyFields.PLACEHOLDER_VALUE }
        val meal = meals.firstOrNull { FoodMatcher.normalize(it.first) == wantedMeal }
            ?: meals.firstOrNull {
                val n = FoodMatcher.normalize(it.first)
                wantedMeal.isNotEmpty() && (n.contains(wantedMeal) || wantedMeal.contains(n))
            }
            ?: return none("Couldn't find this meal on the reservation page.")
        if (page.selectedMeal != meal.second) page = api.selectMeal(page, meal.second)

        // ---- date: step through the weeks until the day is on screen ----
        fun dayOf(p: ReservationPage) = p.days.firstOrNull { JalaliCalendar.parse(it.dateLabel) == date }

        var steps = 0
        while (dayOf(page) == null && steps < 12) {
            val dates = page.days.mapNotNull { JalaliCalendar.parse(it.dateLabel) }
            val first = dates.minOrNull() ?: break
            val last = dates.maxOrNull() ?: break
            page = when {
                date < first -> if (page.lastWeek.isUsable) api.clickLastWeek(page) else break
                date > last -> if (page.nextWeek.isUsable) api.clickNextWeek(page) else break
                else -> break
            }
            steps++
        }
        var day = dayOf(page) ?: return none("That date isn't available on the reservation page.")

        // ---- already reserved: the site won't allow a purchase, so touch nothing ----
        day.reservedOption?.let { return DayFoodsResult(emptyList(), reservedFood = it.label) }

        // ---- self: preferred one, otherwise the first real one ----
        var selfUsed: String? = day.selfLabel?.takeIf { it.isNotBlank() }
        if (day.cafeteriaFieldName != null) {
            val selfs = day.cafeteriaOptions.filter { it.second != LegacyFields.PLACEHOLDER_VALUE }
            val target = FoodMatcher.bestSelf(preferredSelf, selfs.map { it.first })?.let { selfs[it] }
                ?: selfs.firstOrNull()
                ?: return none("No cafeteria is offered on that day.")
            selfUsed = target.first

            val alreadyThere = day.selectedCafeteria == target.second && day.dietOptions.isNotEmpty()
            val canSwitch = day.status == DayStatus.SELECT_CAFETERIA || day.status == DayStatus.SELECT_DIET
            if (!alreadyThere && canSwitch) {
                // Nothing is reserved for this day (checked above), so this only reveals the menu.
                page = api.selectCafeteria(page, day, target.second)
                day = dayOf(page) ?: return none("That date isn't available on the reservation page.")
                day.reservedOption?.let { return DayFoodsResult(emptyList(), reservedFood = it.label) }
            }
        }

        val foods = day.dietOptions
            .filter { it.label.isNotBlank() }
            .map { DayFood(it.label.trim(), it.priceRial, it.priceToman) }
            .distinctBy { it.name to it.priceRial }
        return if (foods.isEmpty()) none(day.message ?: "No foods are listed for that date.")
        else DayFoodsResult(foods, selfUsed = selfUsed)
    }
}
