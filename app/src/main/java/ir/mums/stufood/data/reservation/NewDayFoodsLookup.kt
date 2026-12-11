package ir.mums.stufood.data.reservation

import ir.mums.stufood.util.FoodMatcher
import ir.mums.stufood.util.JalaliCalendar
import ir.mums.stufood.util.JalaliDate
import ir.mums.stufood.util.Money
import java.time.LocalDate

/**
 * Reads the foods offered on one date from the NEW reservation menu. Used by the
 * buy-food auto-search, which needs a day's menu without touching any reservation.
 *
 * Requests made (all read-only, exactly the ones the new page itself makes):
 *  1. `NewReserveFood.aspx` (shell)      -> the meal list, to find the meal id
 *  2. `GetWeekData`                      -> the week's days, each with its cafeteria ("self") options
 *  3. `GetSubSelfOptions`                -> sub-cafeterias of the chosen self (if any)
 *  4. `GetFoodsForSelf`                  -> the foods of that self on that day
 *
 * It never calls `ReserveFood`, `CancelReservedFood` or any other state-changing method.
 */
class NewDayFoodsLookup(private val api: NewReservationApi) {

    suspend fun fetchDayFoods(date: JalaliDate, mealLabel: String, preferredSelf: String): DayFoodsResult {
        fun none(msg: String) = DayFoodsResult(emptyList(), problem = msg)

        // ---- meal ----
        val shell = api.fetchShell()
        val wantedMeal = FoodMatcher.normalize(mealLabel)
        val meal = shell.meals.firstOrNull { FoodMatcher.normalize(it.name) == wantedMeal }
            ?: shell.meals.firstOrNull {
                val n = FoodMatcher.normalize(it.name)
                wantedMeal.isNotEmpty() && n.isNotEmpty() && (n.contains(wantedMeal) || wantedMeal.contains(n))
            }
            ?: return none("Couldn't find this meal on the reservation page.")

        // ---- date: the week containing it (weeks run Saturday..Friday) ----
        val g = JalaliCalendar.jalaliToGregorian(date.year, date.month, date.day)
        val weekStart = WeekMath.weekStart(LocalDate.of(g.year, g.month, g.day))
        val day = api.loadWeek(meal.id, weekStart)
            .firstOrNull { JalaliCalendar.parse(it.date) == date }
            ?: return none("That date isn't available on the reservation page.")

        // ---- already reserved: the site won't allow a purchase, so touch nothing ----
        if (day.hasReservation) {
            val name = day.foods.firstOrNull { it.id == day.reservedFoodId && it.selected }?.name
                ?: day.foods.firstOrNull { it.isReservation }?.name
                ?: day.foods.firstOrNull { it.id == day.reservedFoodId }?.name
                ?: "-"
            return DayFoodsResult(emptyList(), reservedFood = name)
        }
        if (day.hasDaySale) return none(day.daySale)

        // ---- self: preferred one, otherwise the one already set, otherwise the first real one ----
        val selfs = day.selfOptions.filter { it.id > 0 }
        val target: NewOption = FoodMatcher.bestSelf(preferredSelf, selfs.map { it.name })?.let { selfs[it] }
            ?: selfs.firstOrNull { it.id == day.selfId }
            ?: selfs.firstOrNull()
            ?: return none(
                if (day.foodStatus.isNotBlank()) day.foodStatus else "No cafeteria is offered on that day."
            )

        // ---- foods of that self (sub-self is only a refinement of the self) ----
        val sub = api.fetchSubSelfs(target.id)
        val subIds: List<Int> = when {
            !sub.hasSubSelf -> listOf(0)
            // keep the day's own sub-self first if it belongs to this self, then the others
            else -> (listOf(day.subSelfId).filter { s -> target.id == day.selfId && sub.options.any { it.id == s } } +
                sub.options.map { it.id }).distinct()
        }
        var foods: List<NewFood> = emptyList()
        for (subId in subIds) {
            foods = api.fetchFoods(meal.id, day.date, target.id, subId)
            if (foods.isNotEmpty()) break
        }

        // The server may flag the reserved food on this list even if the week data didn't.
        foods.firstOrNull { it.isReservation }?.let { return DayFoodsResult(emptyList(), reservedFood = it.name) }

        val result = foods
            .filter { it.name.isNotBlank() }
            .map { DayFood(it.name.trim(), it.priceRial, it.priceRial?.let(Money::formatRialAsToman)) }
            .distinctBy { it.name to it.priceRial }
        return if (result.isEmpty()) none(day.foodStatus.ifBlank { "No foods are listed for that date." })
        else DayFoodsResult(result, selfUsed = target.name)
    }
}
