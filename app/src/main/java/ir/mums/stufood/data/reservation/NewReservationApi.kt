package ir.mums.stufood.data.reservation

import ir.mums.stufood.data.net.StufoodEndpoints
import ir.mums.stufood.data.net.StufoodHttp
import org.json.JSONObject
import java.time.LocalDate

/**
 * The NEW reservation menu (NewReserveFood.aspx).
 *
 * Unlike the old WebForms page there are no ViewState postbacks: the page is a static
 * shell and everything else is JSON PageMethods under `NewReserveFood.aspx/<Method>`
 * (verified against captured HARs; the methods that are not in a HAR — cancel, deliver,
 * reject, the exchange calls, comments — follow the site's own JavaScript,
 * NewReserveFood.js, line for line).
 *
 * Every function is cancellable: cancel the coroutine and the HTTP call is cancelled.
 */
class NewReservationApi(private val http: StufoodHttp) {

    private val page = StufoodEndpoints.NEW_RESERVATION

    private suspend fun call(method: String, payload: JSONObject = JSONObject()): Any? =
        http.postPageMethod(page, method, payload)

    // ---------------------------------------------------------------- page shell

    /** Meals, student label, credit. @throws ir.mums.stufood.data.SessionExpiredException if logged out. */
    suspend fun fetchShell(): NewReservationShell =
        NewReservationShellParser.parse(http.getText(page, referer = StufoodEndpoints.MAIN_STUDENT))

    // ---------------------------------------------------------------- week

    suspend fun loadWeek(mealId: Int, weekStart: LocalDate): List<NewDay> =
        NewReservationJson.parseWeek(
            call(
                "GetWeekData",
                JSONObject()
                    .put("mealId", mealId)
                    .put("stuNum", "")   // only staff browsing another student's menu use this
                    .put("weekStartDate", WeekMath.toServer(weekStart))
            )
        )

    /** The server derives "which week" from the last [loadWeek] call, so call this after it. */
    suspend fun loadSummary(): List<NewWeekSummaryItem> =
        NewReservationJson.parseSummary(call("GetWeekReserveSummary"))

    suspend fun fetchSubSelfs(selfId: Int): NewSubSelfOptions =
        NewReservationJson.parseSubSelfs(call("GetSubSelfOptions", JSONObject().put("selfId", selfId)))

    suspend fun fetchFoods(mealId: Int, date: String, selfId: Int, subSelfId: Int): List<NewFood> =
        NewReservationJson.parseFoods(
            call(
                "GetFoodsForSelf",
                JSONObject()
                    .put("mealId", mealId)
                    .put("date", date)
                    .put("selfId", selfId)
                    .put("subSelfId", subSelfId)
            )
        )

    // ---------------------------------------------------------------- reservations

    suspend fun reserve(food: NewFood, date: String, selfId: Int, subSelfId: Int): NewActionResult =
        NewReservationJson.parseActionResult(
            call(
                "ReserveFood",
                JSONObject()
                    .put("foodId", food.id)
                    .put("hashid", food.hashId)
                    .put("date", date)
                    .put("selfId", selfId)
                    .put("subSelfId", subSelfId)
            )
        )

    suspend fun cancelReservation(food: NewFood): NewActionResult =
        NewReservationJson.parseActionResult(
            call(
                "CancelReservedFood",
                JSONObject()
                    .put("dietId", food.id.toString())
                    .put("hashid", food.hashId)
                    .put("bsid", food.bsid)
            )
        )

    suspend fun deliver(bsid: Long, date: String, mealId: Int): NewActionResult =
        NewReservationJson.parseActionResult(call("DeliverReservedFood", deliveryPayload(bsid, date, mealId)))

    suspend fun rejectDelivery(bsid: Long, date: String, mealId: Int): NewActionResult =
        NewReservationJson.parseActionResult(call("RejectReservedFood", deliveryPayload(bsid, date, mealId)))

    private fun deliveryPayload(bsid: Long, date: String, mealId: Int) =
        JSONObject().put("bsid", bsid).put("date", date).put("mealId", mealId)

    // ---------------------------------------------------------------- exchange

    suspend fun sellFood(request: NewSellRequest): NewActionResult =
        NewReservationJson.parseActionResult(
            call(
                "SellFoodRequest",
                JSONObject()
                    .put("bsid", request.bsid)
                    .put("foodid", request.foodId)
                    .put("hashid", request.hashId)
                    .put("selecttype", request.type)
                    .put("destselfId", request.destSelfId)
                    .put("foodForExchangeId", request.foodForExchangeId)
                    .put("targetStudentNumber", request.targetStudentNumber)
            )
        )

    suspend fun cancelSellFood(food: NewFood, foodDate: String): NewActionResult =
        NewReservationJson.parseActionResult(
            call(
                "CancelSellFoodRequest",
                JSONObject()
                    .put("bsid", food.bsid)
                    .put("foodid", food.id.toString())
                    .put("hashid", food.hashId)
                    .put("foodDate", foodDate)
            )
        )

    /** Cafeterias the reserved food can be swapped at (exchange type 2). */
    suspend fun fetchExchangeSelfs(mealId: Int, foodId: String, foodDate: String): List<NewOption> =
        NewReservationJson.parseValueTextOptions(
            call(
                "GetSelfData",
                JSONObject()
                    .put("_foodMeal", mealId.toString())
                    .put("_fid", foodId)
                    .put("_foodDate", foodDate)
            )
        )

    /** Foods available for swapping at [selfId] (exchange type 2). */
    suspend fun fetchExchangeFoods(mealId: Int, foodId: String, selfId: Int, foodDate: String): List<NewOption> =
        NewReservationJson.parseValueTextOptions(
            call(
                "GetFoodData",
                JSONObject()
                    .put("_foodMeal", mealId.toString())
                    .put("_fid", foodId)
                    .put("_sid", selfId.toString())
                    .put("_foodDate", foodDate)
            )
        )

    /** Exchange type 3: looks up the other student. */
    suspend fun searchDestinationStudent(
        studentNumber: String, foodId: String, foodDate: String, mealId: Int, type: Int
    ): NewStudentSearchResult? =
        NewReservationJson.parseStudentSearch(
            call(
                "SearchDestinationStudent",
                JSONObject()
                    .put("_destStuNum", studentNumber)
                    .put("_foodId", foodId)
                    .put("_foodDate", foodDate)
                    .put("_foodMeal", mealId.toString())
                    .put("_selectedValue", type.toString())
            )
        )

    // ---------------------------------------------------------------- comments

    suspend fun saveComment(bsid: Long, title: String, subjectId: Int, comment: String): NewActionResult =
        NewReservationJson.parseActionResult(
            call(
                "SaveFoodComment",
                JSONObject()
                    .put("bsid", bsid)
                    .put("title", title)
                    .put("subjectId", subjectId)
                    .put("comment", comment)
            )
        )

    // ---------------------------------------------------------------- telemetry

    /**
     * The site logs navigation/selection actions through this endpoint; its own page calls
     * it on every week/meal/self change. Best effort: failures are swallowed.
     */
    suspend fun logAction(actionType: String, oldValue: String, newValue: String, details: String) {
        try {
            call(
                "LogUserAction",
                JSONObject()
                    .put("actionType", actionType)
                    .put("oldValue", oldValue)
                    .put("newValue", newValue)
                    .put("details", details)
            )
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (_: Exception) {
            // telemetry only
        }
    }
}
