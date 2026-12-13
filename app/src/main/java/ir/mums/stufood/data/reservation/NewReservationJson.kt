package ir.mums.stufood.data.reservation

import ir.mums.stufood.data.history.isNotReservedLabel
import org.json.JSONArray
import org.json.JSONObject

/*
 * Parsing of the JSON the new reservation page's endpoints return. Pure functions, no
 * Android types other than org.json, so they can be unit-tested on the JVM.
 *
 * org.json gotchas handled here:
 *  - `optString` on a JSON `null` returns the TEXT "null" on Android, hence [text].
 *  - The server sends ids as strings ("25520") in some places and numbers in others,
 *    hence [intValue] / [longValue].
 *  - Boolean flags are `true`/`false`, but the site's own JS also accepts 1 and "true",
 *    so [flag] does the same.
 */

internal fun JSONObject.text(key: String): String? =
    if (isNull(key)) null else opt(key)?.toString()

internal fun JSONObject.textOrEmpty(key: String): String = text(key).orEmpty()

internal fun JSONObject.intValue(key: String): Int = longValue(key).let {
    if (it > Int.MAX_VALUE || it < Int.MIN_VALUE) 0 else it.toInt()
}

internal fun JSONObject.longValue(key: String): Long = when (val v = opt(key)) {
    is Number -> v.toLong()
    is String -> v.trim().toLongOrNull() ?: 0L
    else -> 0L
}

internal fun JSONObject.flag(key: String): Boolean = when (val v = opt(key)) {
    is Boolean -> v
    is Number -> v.toInt() != 0
    is String -> v.trim().equals("true", ignoreCase = true) || v.trim() == "1"
    else -> false
}

private inline fun <T> JSONArray?.mapObjects(transform: (JSONObject) -> T): List<T> {
    if (this == null) return emptyList()
    val out = ArrayList<T>(length())
    for (i in 0 until length()) {
        optJSONObject(i)?.let { out.add(transform(it)) }
    }
    return out
}

internal object NewReservationJson {

    /** `GetWeekData` -> the days of the week. */
    fun parseWeek(d: Any?): List<NewDay> =
        (d as? JSONArray).mapObjects { parseDay(it) }

    fun parseDay(o: JSONObject): NewDay = NewDay(
        dayIndex = o.intValue("dayIndex"),
        date = o.textOrEmpty("date"),
        dayName = o.textOrEmpty("dayName"),
        foodStatus = o.textOrEmpty("foodStatus"),
        selfId = o.intValue("selfId"),
        subSelfId = o.intValue("subSelfId"),
        hasSubSelf = o.flag("hasSubSelf"),
        reservedFoodId = o.intValue("reservedFoodId"),
        canReserve = o.flag("canReserve"),
        canCancel = o.flag("canCancel"),
        canChangeSelf = o.flag("canChangeSelf"),
        canGetDaySale = o.flag("canGetDaySell"),
        allowDelivery = o.flag("allowDeliveryFood"),
        allowNotDelivery = o.flag("allowNotDeliveryFood"),
        // Note the capital D: the site's JSON really is inconsistent about casing.
        daySale = o.textOrEmpty("DaySale").trim(),
        isPast = o.flag("isPast"),
        hasSurvey = o.flag("hasSurvey"),
        header = NewDayHeader.fromCss(o.textOrEmpty("HeaderClass")),
        selfOptions = parseIdNameOptions(o.optJSONArray("selfOptions")),
        foods = parseFoods(o.optJSONArray("foods"))
    )

    /** `GetFoodsForSelf` -> foods of one cafeteria. */
    fun parseFoods(d: Any?): List<NewFood> =
        (d as? JSONArray).mapObjects { parseFood(it) }

    fun parseFood(o: JSONObject): NewFood {
        val (name, price) = NewFoodLabel.parse(o.textOrEmpty("name"))
        return NewFood(
            id = o.intValue("id"),
            bsid = o.longValue("bsid"),
            selfId = o.intValue("selfid"),
            subSelfId = o.intValue("subSelfId"),
            hashId = o.textOrEmpty("hashid"),
            name = name,
            priceRial = price,
            selected = o.flag("selected"),
            received = o.flag("Reception"),
            allowSell = o.flag("allowSellFood"),
            cancelSell = o.flag("cancelSellFood")
        )
    }

    /** `[{"id": "28", "name": "..."}]` (self / sub-self options). */
    fun parseIdNameOptions(arr: JSONArray?): List<NewOption> =
        arr.mapObjects { NewOption(it.intValue("id"), it.textOrEmpty("name")) }

    /** `[{"Value": "...", "Text": "..."}]` (the exchange dialog's dropdowns). */
    fun parseValueTextOptions(d: Any?): List<NewOption> =
        (d as? JSONArray).mapObjects { NewOption(it.intValue("Value"), it.textOrEmpty("Text")) }
            .filter { it.id > 0 }

    /** `GetSubSelfOptions` */
    fun parseSubSelfs(d: Any?): NewSubSelfOptions {
        val o = d as? JSONObject ?: return NewSubSelfOptions(false, emptyList())
        val options = parseIdNameOptions(o.optJSONArray("options"))
        return NewSubSelfOptions(hasSubSelf = o.flag("hasSubSelf") && options.isNotEmpty(), options = options)
    }

    /** `GetWeekReserveSummary` */
    fun parseSummary(d: Any?): List<NewWeekSummaryItem> =
        (d as? JSONArray).mapObjects {
            NewWeekSummaryItem(
                date = it.textOrEmpty("FaDate"),
                dayName = it.textOrEmpty("DayName"),
                // The site sends the literal "رزرو نشده" placeholder as the DietName of a
                // day with nothing reserved. Normalise it to "" here, at the source, so the
                // summary card shows it as unreserved AND the food history never saves it
                // as a reserved meal.
                dietName = it.textOrEmpty("DietName").trim()
                    .takeIf { name -> !isNotReservedLabel(name) }
                    .orEmpty(),
                selfName = it.text("SelfName")?.takeIf { s -> s.isNotBlank() }
            )
        }

    /** `ReserveFood`, `CancelReservedFood`, `SellFoodRequest`, ... -> `{success, message}`. */
    fun parseActionResult(d: Any?): NewActionResult {
        val o = d as? JSONObject ?: return NewActionResult(false, null)
        return NewActionResult(success = o.flag("success"), message = o.text("message")?.trim()?.ifEmpty { null })
    }

    /** `SearchDestinationStudent` -> `{Message, Color}`. */
    fun parseStudentSearch(d: Any?): NewStudentSearchResult? {
        val o = d as? JSONObject ?: return null
        return NewStudentSearchResult(o.textOrEmpty("Message"), o.text("Color"))
    }
}