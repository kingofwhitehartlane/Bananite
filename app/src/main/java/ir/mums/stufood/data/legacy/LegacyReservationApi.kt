package ir.mums.stufood.data.legacy

import ir.mums.stufood.data.net.StufoodEndpoints
import ir.mums.stufood.data.net.StufoodHttp
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * The OLD reservation page (StudentReserveFood.aspx): a classic ASP.NET WebForm.
 *
 * Kept as a fallback: the site redesign added NewReserveFood.aspx (see
 * [ir.mums.stufood.data.reservation.NewReservationApi]) but the old page is still
 * reachable, and the app lets the user switch back to it.
 * LEGACY-REMOVAL: delete this whole package when the old page goes away.
 *
 * IMPORTANT — read this before touching parseReservationPage / postForm:
 *
 * The real site posts every field of the ASP.NET WebForm on every single postback
 * (that's how classic WebForms / __doPostBack works — the whole form, not just the
 * changed control). Rather than hardcode every hidden field name, we generically walk
 * the parsed HTML form and resend every field we find, only overriding the ones that
 * represent the actual UI action (e.g. a day's cafeteria dropdown, or a diet radio),
 * exactly like a browser would.
 *
 * Also important: requests must be multipart/form-data (the real site's form has a
 * file upload control, ctl00$body$fuAttachment), not URL-encoded.
 *
 * Per-day UI on the reservation page is discovered generically by scanning for
 * `lblDayDate_<N>` elements — that span is present on the page regardless of the
 * day's state (not-allowed, needs-cafeteria, needs-diet, already-reserved, received,
 * not-received, not-reserved, or "no food defined yet"), so it's the one reliable
 * anchor we can enumerate days from. Everything else for that day (cafeteria select,
 * diet table, "no food defined" banner, comment button, cancel button, exchange
 * button) is looked up by the same `<N>` suffix and may or may not be present,
 * depending on state.
 *
 * FOOD EXCHANGE ("تبادل غذا") — read this before touching the exchange functions:
 *
 * When a day's diet is locked (deadline passed, radio disabled) but the site still
 * allows offering the food for exchange, a `btnSellFood` image button appears next to
 * the checked option. Clicking it (site JS: `sellFood(this)`) opens a modal with:
 *   - a radio group (`ctl00$body$rbList`, values 1/2/3) choosing the exchange kind
 *   - two dropdowns (`dpSelectSelf` / `dpFoodForExchange`) shown for one kind
 *   - a student-number search (`txtSearchStuNum` / `btnSearchStuFood`) shown for another
 *   - a confirm button (`btnExchangeFood`)
 * Once a request is placed, the button is replaced by `btnCancelSellFood`.
 *
 * We model this the same way as everything else on this page: clicking `btnSellFood`
 * is submitted as an image-button click (x/y coordinates, same convention as the diet
 * cancel button), and every subsequent step (changing the radio, changing a dropdown,
 * searching for a student, confirming) is submitted as a normal postback carrying the
 * whole form snapshot, exactly like `selectMeal`/`selectCafeteria` do.
 *
 * ASSUMPTION FLAG: `sellFood(this)` is a JS function name, which raises the
 * possibility the real site actually populates the two dropdowns and toggles the
 * modal's sections via a client-side AJAX/PageMethod call rather than a full
 * postback. This code assumes a normal postback (consistent with how every other
 * control on this page behaves). If the exchange dialog renders empty or the
 * dropdowns don't show up correctly in the app, capture a HAR of clicking through
 * the exchange flow on the real site (the same way the login fields were captured)
 * and send it over — the field names above are already correct, only the
 * request/response shape around them might need adjusting.
 */
class LegacyReservationApi(private val http: StufoodHttp) {

    suspend fun fetchReservationPage(): ReservationPage = http.io {
        val response = http.get(StufoodEndpoints.LEGACY_RESERVATION)
        val html = response.use { it.body?.string().orEmpty() }
        LegacyReservationParser.parseReservationPage(html)
    }

    /** Change the meal dropdown (e.g. ناهار). */
    suspend fun selectMeal(current: ReservationPage, mealOptionValue: String): ReservationPage =
        postForm(current, eventTarget = LegacyFields.MEAL, overrides = mapOf(LegacyFields.MEAL to mealOptionValue))

    suspend fun clickToday(current: ReservationPage): ReservationPage {
        if (!current.today.isUsable) return current
        return postForm(
            current,
            eventTarget = "",
            overrides = mapOf(LegacyFields.TODAY_BTN to "امروز"),
            clickedButton = LegacyFields.TODAY_BTN
        )
    }

    suspend fun clickNextWeek(current: ReservationPage): ReservationPage {
        if (!current.nextWeek.isUsable) return current
        return postForm(
            current,
            eventTarget = "",
            overrides = mapOf(LegacyFields.NEXT_WEEK_BTN to "next"),
            clickedButton = LegacyFields.NEXT_WEEK_BTN
        )
    }

    suspend fun clickLastWeek(current: ReservationPage): ReservationPage {
        if (!current.lastWeek.isUsable) return current
        return postForm(
            current,
            eventTarget = "",
            overrides = mapOf(LegacyFields.LAST_WEEK_BTN to "prev"),
            clickedButton = LegacyFields.LAST_WEEK_BTN
        )
    }

    /**
     * Step 1 of reserving a day that's in [DayStatus.SELECT_CAFETERIA]: pick a
     * cafeteria. The server responds with the diet options for that day (the day
     * moves to [DayStatus.SELECT_DIET]).
     */
    suspend fun selectCafeteria(current: ReservationPage, day: DayInfo, cafeteriaValue: String): ReservationPage {
        val fieldName = day.cafeteriaFieldName ?: return current
        return postForm(current, eventTarget = fieldName, overrides = mapOf(fieldName to cafeteriaValue))
    }

    /**
     * Step 2: pick (or change) the actual food for a day whose diet table is showing
     * ([DayStatus.SELECT_DIET] or [DayStatus.RESERVED]). Per the site's behavior this
     * commits the reservation immediately — there's no separate confirm step.
     */
    suspend fun selectDiet(current: ReservationPage, option: DietOption): ReservationPage =
        postForm(current, eventTarget = option.fieldName, overrides = mapOf(option.fieldName to "rdoDiet"))

    /**
     * Cancels an already-reserved diet for a day. On the real site this is an
     * `<input type="image">` button, which browsers submit as `name.x` / `name.y`
     * coordinate fields rather than a normal `__doPostBack` — we mirror that here.
     * Always re-check [DietOption.cancelFieldName] against the freshest page; it's
     * null whenever cancellation isn't available for that option (e.g. once the diet
     * is locked, the site only exposes the exchange flow — see [openExchangeDialog]).
     */
    suspend fun cancelDiet(current: ReservationPage, option: DietOption): ReservationPage? {
        val cancelField = option.cancelFieldName ?: return null
        return postForm(
            current,
            eventTarget = "",
            overrides = emptyMap(),
            extraFields = mapOf("$cancelField.x" to "1", "$cancelField.y" to "1")
        )
    }

    // ----------------------------------------------------------------------
    // FOOD EXCHANGE ("تبادل غذا") — see the class-level doc comment for the model
    // ----------------------------------------------------------------------

    // Opening the exchange dialog needs no request: on the real site `sellFood(this)`
    // only sets the hidden `hdnSelectFood` field and shows a Bootstrap modal that is
    // already present (hidden) in every page response, so [ReservationPage.exchangeDialog]
    // is populated whenever the page is parsed. The food id needed by the later AJAX
    // calls and the confirm postback comes from the button's `attre` attribute
    // ([DietOption.exchangeFoodId]). See ReservationViewModel.openExchangeDialog.

    /**
     * Fetches the list of cafeterias available for food exchange, via the site's
     * `GetSelfData` PageMethod (AJAX, not a full postback). Called when the user
     * selects exchange type "2" (تعویض غذا). The site's JS function is
     * `getSeachSelfData()`.
     */
    suspend fun fetchExchangeSelfOptions(foodMeal: String, foodId: String): List<Pair<String, String>> = http.io {
        val payload = JSONObject().apply {
            put("_foodMeal", foodMeal)
            put("_fid", foodId)
        }.toString()

        val request = Request.Builder()
            .url("${StufoodEndpoints.LEGACY_RESERVATION}/GetSelfData")
            .header("Content-Type", "application/json; charset=utf-8")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", StufoodEndpoints.LEGACY_RESERVATION)
            .header("Accept", "*/*")
            .header("Origin", StufoodEndpoints.BASE)
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val response = http.client.newCall(request).execute()
        val text = response.use { it.body?.string().orEmpty() }
        parseAjaxOptionsResponse(text)
    }

    /**
     * Fetches the list of foods available for exchange at a given cafeteria, via the
     * site's `GetFoodData` PageMethod (AJAX). Called when the user picks a cafeteria
     * in the "تعویض غذا" flow. The site's JS is the `dpSelectSelf.change` handler.
     */
    suspend fun fetchExchangeFoodOptions(foodMeal: String, foodId: String, selfId: String): List<Pair<String, String>> = http.io {
        val payload = JSONObject().apply {
            put("_foodMeal", foodMeal)
            put("_fid", foodId)
            put("_sid", selfId)
        }.toString()

        val request = Request.Builder()
            .url("${StufoodEndpoints.LEGACY_RESERVATION}/GetFoodData")
            .header("Content-Type", "application/json; charset=utf-8")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", StufoodEndpoints.LEGACY_RESERVATION)
            .header("Origin", StufoodEndpoints.BASE)
            .header("Accept", "*/*")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val response = http.client.newCall(request).execute()
        val text = response.use { it.body?.string().orEmpty() }
        parseAjaxOptionsResponse(text)
    }

    /**
     * Parses the JSON response from an ASP.NET PageMethod, which wraps the result
     * in a `d` property. The exchange dropdowns return arrays of
     * `{ "Value": "...", "Text": "..." }` objects.
     */
    private fun parseAjaxOptionsResponse(text: String): List<Pair<String, String>> {
        val arr = try {
            JSONObject(text).optJSONArray("d")
        } catch (_: Exception) { null } ?: return emptyList()

        val result = mutableListOf<Pair<String, String>>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i)
            val label = item?.optString("Text")?.trim().orEmpty()
            val value = item?.optString("Value")?.trim().orEmpty()
            result.add(label to value)
        }
        return result
    }

    /**
     * Looks up a destination student by number, for the "تعویض غذا با سایرین" flow.
     * This IS a real postback (the search button is a submit button), but it must
     * carry `hdnSelectFood` and `rbList` so the server knows which food and which
     * exchange type the request belongs to.
     */
    suspend fun searchDestinationStudent(current: ReservationPage, request: ExchangeRequest): ReservationPage =
        postForm(
            current,
            eventTarget = "",
            overrides = mapOf(
                LegacyFields.SELECTED_FOOD_ID to request.foodId,
                LegacyFields.EXCHANGE_TYPE to request.exchangeType,
                LegacyFields.EXCHANGE_STUDENT_NUM to request.studentNumber,
                LegacyFields.HF_SELECTED_VALUE to request.exchangeType   // matches the captured HAR
            ),
            extraFields = mapOf(LegacyFields.EXCHANGE_STUDENT_SEARCH_BTN to "جستجو")
        )

    /**
     * Confirms & submits whichever exchange request is currently configured in the dialog.
     * This is a real postback (the confirm button is a submit button). The site's JS
     * `btnExchangeFood()` function sets hidden fields from the dropdowns before allowing
     * the submit — we do the same via [ExchangeRequest].
     */
    suspend fun confirmExchange(current: ReservationPage, request: ExchangeRequest): ReservationPage {
        val overrides = mutableMapOf(
            LegacyFields.SELECTED_FOOD_ID to request.foodId,
            LegacyFields.EXCHANGE_TYPE to request.exchangeType,
            LegacyFields.HF_SELECTED_VALUE to request.exchangeType
        )
        if (request.exchangeType == "2") {
            // The JS sets these hidden fields from the dropdown values before submitting.
            overrides[LegacyFields.SELECTED_SELF_FOR_EXCHANGE] = request.selectedSelf
            overrides[LegacyFields.SELECTED_FOOD_FOR_EXCHANGE] = request.selectedFood
            // Also send the dropdown values themselves, as the browser would.
            overrides[LegacyFields.EXCHANGE_SELF] = request.selectedSelf
            overrides[LegacyFields.EXCHANGE_FOOD] = request.selectedFood
        }
        if (request.exchangeType == "3") {
            overrides[LegacyFields.EXCHANGE_STUDENT_NUM] = request.studentNumber
        }
        return postForm(
            current,
            eventTarget = "",
            overrides = overrides,
            extraFields = mapOf(LegacyFields.EXCHANGE_CONFIRM_BTN to "تایید و ثبت درخواست")
        )
    }

    /**
     * Withdraws a pending exchange offer for [option] (the `btnCancelSellFood` image
     * button that replaces `btnSellFood` once a request has been placed).
     */
    suspend fun cancelExchange(current: ReservationPage, option: DietOption): ReservationPage? {
        val cancelField = option.cancelExchangeFieldName ?: return null
        return postForm(
            current,
            eventTarget = "",
            overrides = emptyMap(),
            extraFields = mapOf("$cancelField.x" to "1", "$cancelField.y" to "1")
        )
    }

    private val navButtons = listOf(LegacyFields.NEXT_WEEK_BTN, LegacyFields.LAST_WEEK_BTN, LegacyFields.TODAY_BTN)

    private suspend fun postForm(
        current: ReservationPage,
        eventTarget: String,
        overrides: Map<String, String>,
        clickedButton: String? = null,
        extraFields: Map<String, String> = emptyMap()
    ): ReservationPage = http.io {
        val bodyBuilder = MultipartBody.Builder().setType(MultipartBody.FORM)

        // Start from every field we found on the page (hidden inputs, text inputs,
        // selects, checked radios/checkboxes) so nothing the server expects goes
        // missing — this mirrors what a real browser submits.
        val fields = LinkedHashMap(current.fieldSnapshot)

        fields["__EVENTTARGET"] = eventTarget
        fields["__EVENTARGUMENT"] = ""

        overrides.forEach { (k, v) -> fields[k] = v }

        // Nav buttons (Next week / Previous week / Today) are only sent when
        // "clicked" — drop the others so we don't imply pressing several at once.
        navButtons.forEach { name -> if (name != clickedButton) fields.remove(name) }

        fields.forEach { (name, value) ->
            if (name == LegacyFields.FILE_UPLOAD) return@forEach // handled below
            bodyBuilder.addFormDataPart(name, value)
        }
        extraFields.forEach { (name, value) -> bodyBuilder.addFormDataPart(name, value) }

        // Empty file part, matching the real request's untouched file input.
        bodyBuilder.addFormDataPart(
            LegacyFields.FILE_UPLOAD, "",
            "".toRequestBody("application/octet-stream".toMediaType())
        )

        val request = Request.Builder()
            .url(StufoodEndpoints.LEGACY_RESERVATION)
            .header("Referer", StufoodEndpoints.LEGACY_RESERVATION)
            .header("Origin", StufoodEndpoints.BASE)
            .post(bodyBuilder.build())
            .build()

        val response = http.client.newCall(request).execute()
        val html = response.use { it.body?.string().orEmpty() }
        LegacyReservationParser.parseReservationPage(html)
    }
}
