package ir.mums.stufood.data

import android.util.Log
import android.content.Context
import android.webkit.WebSettings
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.FormBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.StateFlow

import ir.mums.stufood.util.FoodMatcher
import ir.mums.stufood.util.JalaliCalendar
import ir.mums.stufood.util.JalaliDate

/**
 * Talks to stufood.mums.ac.ir.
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
 *
 * BUY FOOD ("دریافت غذا" on BuyFood.aspx) — read this before touching the buy functions:
 *
 * Receiving a food is a plain ASP.NET postback whose __EVENTTARGET is the template
 * LinkButton inside the grdFoods DevExpress grid, e.g.
 *     ctl00$body$grdFoods$cell0_4$TC$lbtnBuy      (row 0, column 4)
 *     ctl00$body$grdFoods$cell1_4$TC$lbtnBuy      (row 1, column 4)   ...and so on.
 * (Verified from a captured HAR of a real purchase.) The whole form snapshot is
 * posted urlencoded; there is NO "<name>=value" or "<name>.x" for this control — only
 * __EVENTTARGET. The site reports the result through an inline `alert('...')`, which
 * we surface as [BuyFoodPage.message].
 */
class StufoodRepository(
    private val cookieJar: InMemoryCookieJar,
    context: Context
) {
    private val appContext = context.applicationContext

    /** Built once, on the first request (OkHttp worker thread — never main). */
    private val chromeHeaders: List<Pair<String, String>> by lazy { buildChromeHeaders(appContext) }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .addInterceptor { chain ->
            val builder = chain.request().newBuilder()
            chromeHeaders.forEach { (name, value) -> builder.header(name, value) }
            chain.proceed(builder.build())
        }
        .build()

    private val host = "stufood.mums.ac.ir"
    private val baseUrl = "https://$host"
    private val reservationUrl = "$baseUrl/WebForm/StudentReserveFood.aspx"
    private val mainStudentUrl = "$baseUrl/WebForm/Student/Form_MainStudent.aspx"

    private val buyFoodUrl = "$baseUrl/WebForm/Student/BuyFood.aspx"

    private object BuyFields {
        const val DATE = "ctl00\$body\$pdFromDate"
        const val MEAL = "ctl00\$body\$dpFoodMeals"
        const val SEARCH_BTN = "ctl00\$body\$btnSearch"
        const val GRID_FOODS = "ctl00\$body\$grdFoods"
        const val GRID_ALL = "ctl00\$body\$grdAll"
        const val DX_FILTER_MENU =
            "{&quot;selectedItemIndexPath&quot;:&quot;&quot;,&quot;checkedState&quot;:&quot;&quot;}"
    }

    /**
     * True only between a successful [login] and [clearSession].
     *
     * Cookies alone can't tell us: ASP.NET hands out an anonymous `ASP.NET_SessionId`
     * as soon as the login page is fetched, so "has a session cookie" is also true
     * for a user who has never logged in.
     */
    @Volatile
    private var authenticated = false

    // In-memory cache for the student's full name
    private val _studentName = MutableStateFlow<String?>(null)
    val studentName: StateFlow<String?> = _studentName
    private val _sessionEpoch = MutableStateFlow(0)
    val sessionEpoch: StateFlow<Int> = _sessionEpoch

    /** Full name shown on the student's main page (#body_lblFullname). Null if not logged in / not found. */
    suspend fun fetchStudentFullName(): String? = withClient {
        val response = get(mainStudentUrl)
        val html = response.use { it.body?.string().orEmpty() }
        val doc = Jsoup.parse(html, mainStudentUrl)
        val name = doc.getElementById("body_lblFullname")?.text()?.trim()?.takeIf { it.isNotEmpty() }
        if (name != null) {
            _studentName.value = name // Cache it in the repository
        }
        name
    }

    // ----------------------------------------------------------------------
    // CHROME FINGERPRINT — what a stock, up-to-date Chrome on Android sends
    // ----------------------------------------------------------------------

    /** Fallback ONLY for devices with no usable WebView. Keep roughly current. */
    private val fallbackChromeMajor = "143"

    private fun buildChromeHeaders(context: Context): List<Pair<String, String>> {
        val major = webViewChromeMajor(context) ?: fallbackChromeMajor
        val tablet = context.resources.configuration.smallestScreenWidthDp >= 600

        // Chrome 110+ "reduced" UA: Android frozen at 10, model replaced by "K",
        // minor frozen at 0.0.0 — identical on every default Chrome phone.
        // Android tablets omit the "Mobile" token (and report ?0 below).
        val ua = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/$major.0.0.0 " +
            (if (tablet) "" else "Mobile ") + "Safari/537.36"

        return listOf(
            "User-Agent" to ua,
            // Low-entropy client hints: Chrome sends these on every HTTPS request.
            // The GREASE brand rotates per Chrome version; this is a fixed,
            // plausible stand-in, not an exact match for every major.
            "Sec-CH-UA" to
                "\"Chromium\";v=\"$major\", \"Not;A=Brand\";v=\"99\", \"Google Chrome\";v=\"$major\"",
            "Sec-CH-UA-Mobile" to (if (tablet) "?0" else "?1"),
            "Sec-CH-UA-Platform" to "\"Android\"",
            "Accept-Language" to acceptLanguage()
        )
    }

    /** Chrome echoes the phone's language, e.g. "fa-IR,fa;q=0.9,en-US;q=0.8,en;q=0.7". */
    private fun acceptLanguage(): String {
        val l = Locale.getDefault()
        val tag = l.toLanguageTag()
        val lang = l.language
        return if (lang == "en") "$tag,en;q=0.9" else "$tag,$lang;q=0.9,en-US;q=0.8,en;q=0.7"
    }

    /** WebView is Chromium and store-updated, so its UA carries a current major. */
    private fun webViewChromeMajor(context: Context): String? = try {
        Regex("""Chrome/(\d+)""")
            .find(WebSettings.getDefaultUserAgent(context))
            ?.groupValues?.get(1)
    } catch (t: Throwable) {
        null
    }
        
    // Field names taken directly from a captured browser session (HAR).
    private object Fields {
        const val MEAL = "ctl00\$body\$dpFoodMeal"
        const val NEXT_WEEK_BTN = "ctl00\$body\$btnNextWeek"
        const val LAST_WEEK_BTN = "ctl00\$body\$btnlastWeek"
        const val TODAY_BTN = "ctl00\$body\$btnToday"
        const val FILE_UPLOAD = "ctl00\$body\$fuAttachment"
        const val CREDIT_ELEMENT_ID = "body_lblStuCredit"
        const val PLACEHOLDER_VALUE = "0"

        // ---- Food exchange ("تبادل غذا") modal ----
        const val EXCHANGE_TYPE = "ctl00\$body\$rbList"
        const val EXCHANGE_SELF = "ctl00\$body\$dpSelectSelf"
        const val EXCHANGE_FOOD = "ctl00\$body\$dpFoodForExchange"
        const val EXCHANGE_STUDENT_NUM = "ctl00\$body\$txtSearchStuNum"
        const val EXCHANGE_STUDENT_SEARCH_BTN = "ctl00\$body\$btnSearchStuFood"
        const val EXCHANGE_CONFIRM_BTN = "ctl00\$body\$btnExchangeFood"

        // ---- Hidden fields that the site's JS populates before a postback ----
        const val SELECTED_FOOD_ID = "ctl00\$body\$hdnSelectFood"
        const val SELECTED_SELF_FOR_EXCHANGE = "ctl00\$body\$hdnSelectedSelfForExchange"
        const val SELECTED_FOOD_FOR_EXCHANGE = "ctl00\$body\$hdnSelectedFoodForExchange"
        // Mirrors rbList — the site's JS sets this for types 3/4 before submitting
        const val HF_SELECTED_VALUE = "ctl00\$body\$hfSelectedValue"
    }

    // Badge labels for the header <div>'s CSS class, per the legend on the site:
    //   NotRecivedFood, RecivedFood, DaySeal, ChangeFood, OnlineDaySaleReserve,
    //   NoReserve, NoFoodChange, OnlineDaySaleWaitingReserve
    private val statusBadgeLabels = mapOf(
        "NotRecivedFood" to "دریافت نکرده",
        "RecivedFood" to "دریافت کرده",
        "DaySeal" to "روز فروش",
        "ChangeFood" to "امکان تغییر غذا",
        "OnlineDaySaleReserve" to "روزفروش آنلاین",
        "NoReserve" to "مهلت رزرو گذشته است",
        "NoFoodChange" to "عدم امکان تغییر غذا",
        "OnlineDaySaleWaitingReserve" to "در لیست انتظار تایید روزفروش"
    )

    // ----------------------------------------------------------------------
    // LOGIN
    // ----------------------------------------------------------------------

    suspend fun fetchLoginPage(): LoginPageData = withClient {
        val loginUrl = "$baseUrl/Default.aspx"
        val response = get(loginUrl)
        val html = response.use { it.body?.string().orEmpty() }
        val doc = Jsoup.parse(html, loginUrl)

        // absUrl() resolves relative paths ("Captcha.ashx", "/x/y.png", "../z") against the
        // page URL and returns "" when the element or its src is missing. In that case we
        // must not request anything: the old code built "$baseUrl/" + "" and downloaded the
        // site's home page, then tried to decode that HTML as an image.
        val captchaSrc = (doc.selectFirst("#imgCaptcha") ?: doc.selectFirst("#body_imgCaptcha"))
            ?.absUrl("src").orEmpty()

        val captchaBytes: ByteArray? = if (captchaSrc.isNotEmpty()) {
            try {
                get(captchaSrc, accept = imageAccept).use { if (it.isSuccessful) it.body?.bytes() else null }
            } catch (_: Exception) { null }
        } else null

        LoginPageData(captchaImage = captchaBytes)
    }

    suspend fun login(username: String, password: String, captcha: String): LoginResult = withClient {
        // Safely build JSON payload using org.json.JSONObject to handle escaping automatically
        val jsonPayload = org.json.JSONObject().apply {
            put("username", username)
            put("password", password)
            put("captcha", captcha)
        }.toString()

        val mediaType = "application/json; charset=utf-8".toMediaType()
        val body = jsonPayload.toRequestBody(mediaType)

        val request = Request.Builder()
            .url("$baseUrl/Default.aspx/login")
            .header("Content-Type", "application/json; charset=utf-8")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "$baseUrl/Default.aspx")
            .header("Origin", baseUrl)
            .header("Accept", "*/*")
            .post(body)
            .build()

        val response = client.newCall(request).execute()
        val responseText = response.use { it.body?.string().orEmpty() }

        parseLoginResponse(responseText).also { result ->
            if (result is LoginResult.Success) authenticated = true
        }
    }

    /**
     * The endpoint replies with an ASP.NET-style AJAX envelope, e.g.
     * `{"d":{"Key":false,"Value":"ERROR MESSAGE HERE"}}`. We only ever want to show
     * the person the human-readable `Value` — never the surrounding JSON — and we
     * fall back to a generic message if the shape doesn't match what we expect (site
     * change, empty body, etc.) rather than leaking raw JSON/text into the UI.
     */
    private fun parseLoginResponse(responseText: String): LoginResult {
        val d = try {
            org.json.JSONObject(responseText).optJSONObject("d")
        } catch (_: Exception) {
            null
        }

        val key = d?.optBoolean("Key", false) ?: false
        if (key) return LoginResult.Success

        val value = d?.optString("Value")?.trim()
        val message = if (!value.isNullOrEmpty()) value else "Login failed. Please check your credentials and try again."
        return LoginResult.Failure(message)
    }

    fun isLoggedIn(): Boolean = authenticated && cookieJar.hasSessionFor(host)

    fun clearSession() {
        authenticated = false
        cookieJar.clear()
        _studentName.value = null // Clear the cached name on logout
        _sessionEpoch.update { it + 1 }
    }

    // ----------------------------------------------------------------------
    // RESERVATION — page load & navigation
    // ----------------------------------------------------------------------

    suspend fun fetchReservationPage(): ReservationPage = withClient {
        val response = get(reservationUrl)
        val html = response.use { it.body?.string().orEmpty() }
        parseReservationPage(html)
    }

    /** Change the meal dropdown (e.g. ناهار). */
    suspend fun selectMeal(current: ReservationPage, mealOptionValue: String): ReservationPage =
        postForm(current, eventTarget = Fields.MEAL, overrides = mapOf(Fields.MEAL to mealOptionValue))

    suspend fun clickToday(current: ReservationPage): ReservationPage {
        if (!current.today.isUsable) return current
        return postForm(
            current,
            eventTarget = "",
            overrides = mapOf(Fields.TODAY_BTN to "امروز"),
            clickedButton = Fields.TODAY_BTN
        )
    }

    suspend fun clickNextWeek(current: ReservationPage): ReservationPage {
        if (!current.nextWeek.isUsable) return current
        return postForm(
            current,
            eventTarget = "",
            overrides = mapOf(Fields.NEXT_WEEK_BTN to "next"),
            clickedButton = Fields.NEXT_WEEK_BTN
        )
    }

    suspend fun clickLastWeek(current: ReservationPage): ReservationPage {
        if (!current.lastWeek.isUsable) return current
        return postForm(
            current,
            eventTarget = "",
            overrides = mapOf(Fields.LAST_WEEK_BTN to "prev"),
            clickedButton = Fields.LAST_WEEK_BTN
        )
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

    /**
     * The foods offered on [date] for the meal named [mealLabel], read from the reservation page.
     * Walks week by week to the date. The self matching [preferredSelf] is used; if there is
     * none, the first real self. Only READS (the reservation content and sont change it), never calls `selectDiet`. If the day already has a
     * reservation, nothing is changed and [DayFoodsResult.reservedFood] is returned instead.
     */
    suspend fun fetchDayFoods(date: JalaliDate, mealLabel: String, preferredSelf: String): DayFoodsResult {
        fun none(msg: String) = DayFoodsResult(emptyList(), problem = msg)
        var page = fetchReservationPage()

        // ---- meal ----
        val wantedMeal = FoodMatcher.normalize(mealLabel)
        val meals = page.mealOptions.filter { it.second != Fields.PLACEHOLDER_VALUE }
        val meal = meals.firstOrNull { FoodMatcher.normalize(it.first) == wantedMeal }
            ?: meals.firstOrNull {
                val n = FoodMatcher.normalize(it.first)
                wantedMeal.isNotEmpty() && (n.contains(wantedMeal) || wantedMeal.contains(n))
            }
            ?: return none("Couldn't find this meal on the reservation page.")
        if (page.selectedMeal != meal.second) page = selectMeal(page, meal.second)

        // ---- date: step through the weeks until the day is on screen ----
        fun dayOf(p: ReservationPage) = p.days.firstOrNull { JalaliCalendar.parse(it.dateLabel) == date }

        var steps = 0
        while (dayOf(page) == null && steps < 12) {
            val dates = page.days.mapNotNull { JalaliCalendar.parse(it.dateLabel) }
            val first = dates.minOrNull() ?: break
            val last = dates.maxOrNull() ?: break
            page = when {
                date < first -> if (page.lastWeek.isUsable) clickLastWeek(page) else break
                date > last -> if (page.nextWeek.isUsable) clickNextWeek(page) else break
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
            val selfs = day.cafeteriaOptions.filter { it.second != Fields.PLACEHOLDER_VALUE }
            val target = FoodMatcher.bestSelf(preferredSelf, selfs.map { it.first })?.let { selfs[it] }
                ?: selfs.firstOrNull()
                ?: return none("No cafeteria is offered on that day.")
            selfUsed = target.first

            val alreadyThere = day.selectedCafeteria == target.second && day.dietOptions.isNotEmpty()
            val canSwitch = day.status == DayStatus.SELECT_CAFETERIA || day.status == DayStatus.SELECT_DIET
            if (!alreadyThere && canSwitch) {
                // Nothing is reserved for this day (checked above), so this only reveals the menu.
                page = selectCafeteria(page, day, target.second)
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
    suspend fun fetchExchangeSelfOptions(foodMeal: String, foodId: String): List<Pair<String, String>> = withClient {
        val payload = org.json.JSONObject().apply {
            put("_foodMeal", foodMeal)
            put("_fid", foodId)
        }.toString()

        val request = Request.Builder()
            .url("$reservationUrl/GetSelfData")
            .header("Content-Type", "application/json; charset=utf-8")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", reservationUrl)
            .header("Accept", "*/*")
            .header("Origin", baseUrl)
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val response = client.newCall(request).execute()
        val text = response.use { it.body?.string().orEmpty() }
        parseAjaxOptionsResponse(text)
    }

    /**
     * Fetches the list of foods available for exchange at a given cafeteria, via the
     * site's `GetFoodData` PageMethod (AJAX). Called when the user picks a cafeteria
     * in the "تعویض غذا" flow. The site's JS is the `dpSelectSelf.change` handler.
     */
    suspend fun fetchExchangeFoodOptions(foodMeal: String, foodId: String, selfId: String): List<Pair<String, String>> = withClient {
        val payload = org.json.JSONObject().apply {
            put("_foodMeal", foodMeal)
            put("_fid", foodId)
            put("_sid", selfId)
        }.toString()

        val request = Request.Builder()
            .url("$reservationUrl/GetFoodData")
            .header("Content-Type", "application/json; charset=utf-8")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", reservationUrl)
            .header("Origin", baseUrl)
            .header("Accept", "*/*")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val response = client.newCall(request).execute()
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
            org.json.JSONObject(text).optJSONArray("d")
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
                Fields.SELECTED_FOOD_ID to request.foodId,
                Fields.EXCHANGE_TYPE to request.exchangeType,
                Fields.EXCHANGE_STUDENT_NUM to request.studentNumber,
                Fields.HF_SELECTED_VALUE to request.exchangeType   // matches the captured HAR
            ),
            extraFields = mapOf(Fields.EXCHANGE_STUDENT_SEARCH_BTN to "جستجو")
        )

    /**
     * Confirms & submits whichever exchange request is currently configured in the dialog.
     * This is a real postback (the confirm button is a submit button). The site's JS
     * `btnExchangeFood()` function sets hidden fields from the dropdowns before allowing
     * the submit — we do the same via [ExchangeRequest].
     */
    suspend fun confirmExchange(current: ReservationPage, request: ExchangeRequest): ReservationPage {
        val overrides = mutableMapOf(
            Fields.SELECTED_FOOD_ID to request.foodId,
            Fields.EXCHANGE_TYPE to request.exchangeType,
            Fields.HF_SELECTED_VALUE to request.exchangeType
        )
        if (request.exchangeType == "2") {
            // The JS sets these hidden fields from the dropdown values before submitting.
            overrides[Fields.SELECTED_SELF_FOR_EXCHANGE] = request.selectedSelf
            overrides[Fields.SELECTED_FOOD_FOR_EXCHANGE] = request.selectedFood
            // Also send the dropdown values themselves, as the browser would.
            overrides[Fields.EXCHANGE_SELF] = request.selectedSelf
            overrides[Fields.EXCHANGE_FOOD] = request.selectedFood
        }
        if (request.exchangeType == "3") {
            overrides[Fields.EXCHANGE_STUDENT_NUM] = request.studentNumber
        }
        return postForm(
            current,
            eventTarget = "",
            overrides = overrides,
            extraFields = mapOf(Fields.EXCHANGE_CONFIRM_BTN to "تایید و ثبت درخواست")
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

    // ----------------------------------------------------------------------
    // (BuyFood.aspx)
    // ----------------------------------------------------------------------

    suspend fun fetchBuyFoodPage(): BuyFoodPage = withClient {
        val html = get(buyFoodUrl, referer = mainStudentUrl).use { resp ->
            Log.d("StufoodRepo", "BuyFood GET -> HTTP ${resp.code}, ended at ${resp.request.url.encodedPath}")
            if (!resp.isSuccessful) throw IllegalStateException("BuyFood HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
        parseBuyFoodPage(html)
    }

    /** The "جستجو" button: same date + meal the user typed, full-form postback. */
    suspend fun searchBuyFood(current: BuyFoodPage, date: String, mealValue: String): BuyFoodPage =
        postBuyFood(
            current = current,
            overrides = mapOf(BuyFields.DATE to date, BuyFields.MEAL to mealValue),
            extra = mapOf(BuyFields.SEARCH_BTN to "جستجو")
        )

    /**
     * Receives ("دریافت غذا") one of the foods listed in grdFoods.
     *
     * Verified against a captured HAR: the browser posts the whole form with
     * `__EVENTTARGET = ctl00$body$grdFoods$cell<row>_4$TC$lbtnBuy` (and an empty
     * `__EVENTARGUMENT`). The target comes from [ReceiveAction], which is read off the
     * row's own markup (or derived from the row index) — see [parseReceiveAction].
     * The result of the purchase arrives as an inline alert('...'), exposed through
     * [BuyFoodPage.message] on the returned page.
     */
    suspend fun receiveFood(current: BuyFoodPage, row: ExchangeableFood): BuyFoodPage? {
        val a = row.receive ?: return null
        return postBuyFood(current, eventTarget = a.target, eventArgument = a.argument)
    }

    private suspend fun postBuyFood(
        current: BuyFoodPage,
        eventTarget: String = "",
        eventArgument: String = "",
        overrides: Map<String, String> = emptyMap(),
        extra: Map<String, String> = emptyMap()
    ): BuyFoodPage = withClient {
        val fields = LinkedHashMap(current.fieldSnapshot)
        fields["__EVENTTARGET"] = eventTarget
        fields["__EVENTARGUMENT"] = eventArgument
        overrides.forEach { (k, v) -> fields[k] = v }

        val body = FormBody.Builder()
        fields.forEach { (k, v) -> body.add(k, v) }
        extra.forEach { (k, v) -> body.add(k, v) }

        val request = Request.Builder()
            .url(buyFoodUrl)
            .header("Referer", buyFoodUrl)
            .header("Origin", baseUrl)
            .post(body.build())
            .build()

        val response = client.newCall(request).execute()
        val html = response.use {
            Log.d("StufoodRepo", "BuyFood POST target='$eventTarget' -> HTTP ${it.code}")
            if (!it.isSuccessful) throw IllegalStateException("HTTP ${it.code}")
            it.body?.string().orEmpty()
        }
        parseBuyFoodPage(html)
    }

    private fun parseBuyFoodPage(html: String, finalUrl: String = buyFoodUrl): BuyFoodPage {
        val doc = Jsoup.parse(html, finalUrl)

        val mealSelect = doc.selectFirst("select[name='${BuyFields.MEAL}']") ?: run {
            Log.w(
                "StufoodRepo",
                "BuyFood form missing: title='${doc.title()}', length=${html.length}, " +
                    "hasPasswordField=${doc.selectFirst("input[type=password]") != null}"
            )
            throw SessionExpiredException()
        }
        val mealOptions = mealSelect.select("option")
            .map { it.text().trim() to it.attr("value").ifEmpty { it.text() } }
        val selectedMeal = mealSelect.select("option[selected]").firstOrNull()?.attr("value")
            ?: mealOptions.firstOrNull()?.second ?: "-1"
        val date = doc.getElementById("ctl00_body_pdFromDate")?.attr("value").orEmpty()

        // Generic form snapshot (viewstate, eventvalidation, date, meal, filter-row editors…)
        val snapshot = LinkedHashMap(snapshotForm(doc))

        // DevExpress grid state fields + resource lists: JS-built in the browser, so rebuild.
        for ((gridId, field) in listOf(
            "body_grdFoods" to BuyFields.GRID_FOODS,
            "body_grdAll" to BuyFields.GRID_ALL
        )) {
            buildDxGridState(html, gridId)?.let { snapshot[field] = it }
            snapshot["$field\$DXFilterRowMenu"] = BuyFields.DX_FILTER_MENU
        }

        val dxrValueRegex = Regex("DXR\\.axd\\?r=([0-9_]+(?:,[0-9_]+)+)-")
        doc.select("script[src*='DXR.axd?r=']")
            .firstNotNullOfOrNull { dxrValueRegex.find(it.attr("src"))?.groupValues?.get(1) }
            ?.let { snapshot["DXScript"] = it }
        doc.select("link[rel=stylesheet][href*='DXR.axd?r=']")
            .firstNotNullOfOrNull { dxrValueRegex.find(it.attr("href"))?.groupValues?.get(1) }
            ?.let { snapshot["DXCss"] = it }

        val available = doc.select("tr[id^=body_grdFoods_DXDataRow]").map { tr ->
            val c = tr.children()
            // DevExpress numbers data rows by visible index: body_grdFoods_DXDataRow0, ...Row1, ...
            val rowIndex = Regex("DXDataRow(\\d+)$").find(tr.id())?.groupValues?.get(1)?.toIntOrNull()
            ExchangeableFood(
                meal = c.getOrNull(0)?.text()?.trim().orEmpty(),
                menu = c.getOrNull(1)?.text()?.trim().orEmpty(),
                food = c.getOrNull(2)?.text()?.trim()?.trimEnd('-', ' ').orEmpty(),
                self = c.getOrNull(3)?.text()?.trim().orEmpty(),
                receive = c.getOrNull(4)?.let { parseReceiveAction(it, rowIndex, 4) }
            )
        }

        val waiting = doc.select("tr[id^=body_grdAll_DXDataRow]").map { tr ->
            val c = tr.children()
            WaitingFood(
                date = c.getOrNull(0)?.text()?.trim().orEmpty(),
                day = c.getOrNull(1)?.text()?.trim().orEmpty(),
                meal = c.getOrNull(2)?.text()?.trim().orEmpty(),
                food = c.getOrNull(3)?.text()?.trim()?.trimEnd('-', ' ').orEmpty(),
                self = c.getOrNull(4)?.text()?.trim().orEmpty(),
                stock = c.getOrNull(5)?.text()?.trim()?.let { normalizePersianDigits(it) }?.toIntOrNull()
            )
        }

        return BuyFoodPage(
            fieldSnapshot = snapshot,
            date = date,
            mealOptions = mealOptions,
            selectedMeal = selectedMeal,
            availableFoods = available,
            waitingFoods = waiting,
            message = extractAlertMessage(doc)
        )
    }

    /** Rebuilds the hidden JSON the DevExpress client JS would send for a grid. */
    private fun buildDxGridState(html: String, gridId: String): String? {
        val m = Regex(
            "ASPxClientGridView,'$gridId'.*?'stateObject':\\{'keys':\\[(.*?)\\],'callbackState':'([^']*)'",
            RegexOption.DOT_MATCHES_ALL
        ).find(html) ?: return null
        val q = "&quot;"
        val keys = Regex("'([^']*)'").findAll(m.groupValues[1])
            .joinToString(",") { "$q${it.groupValues[1]}$q" }
        return "{${q}keys$q:[$keys],${q}callbackState$q:$q${m.groupValues[2]}$q," +
            "${q}groupLevelState$q:{},${q}selection$q:$q$q,${q}toolbar$q:null}"
    }

    // Matches both:
    //   __doPostBack('target','arg')
    //   WebForm_DoPostBackWithOptions(new WebForm_PostBackOptions("target","arg",true,...))
    // with either quote style (Jsoup has already decoded &quot; / &#39; by the time we see it).
    private val postBackCallRegex = Regex(
        """(?:__doPostBack|WebForm_PostBackOptions)\s*\(\s*(['"])(.*?)\1\s*,\s*(['"])(.*?)\3"""
    )

    // Inline alert('...') / alert("...") with a string literal (the site's way of reporting results).
    private val alertRegex = Regex("""\balert\(\s*(['"])((?:\\.|(?!\1).)*)\1\s*\)""")

    /** Target name of the "receive" LinkButton for a given grid row/column (see class doc). */
    private fun derivedBuyTarget(row: Int, col: Int) =
        "${BuyFields.GRID_FOODS}\$cell${row}_${col}\$TC\$lbtnBuy"

    /**
     * Works out what the "دریافت غذا" cell of one grdFoods row posts when clicked.
     * Whatever the control looks like, the browser's real request is a postback with
     * `__EVENTTARGET=<control's unique name>`, so every branch below yields just that.
     */
    private fun parseReceiveAction(cell: Element, rowIndex: Int?, colIndex: Int): ReceiveAction? {
        // 1) A real postback call in the markup (covers __doPostBack and
        //    WebForm_DoPostBackWithOptions(new WebForm_PostBackOptions(...)), any quoting).
        for (el in cell.select("[href],[onclick]")) {
            postBackCallRegex.find(el.attr("href") + " " + el.attr("onclick"))?.let {
                return ReceiveAction(it.groupValues[2], it.groupValues[4])
            }
        }
        // 2) A named control. The browser's working request used __EVENTTARGET=<name>
        //    (no "<name>=value", no "<name>.x"), so use the name as the event target.
        cell.selectFirst("input[name], button[name]")?.attr("name")?.takeIf { it.isNotBlank() }
            ?.let { return ReceiveAction(it) }
        // 3) Something clickable we can't read: derive from the grid's naming scheme
        //    (grdFoods$cell<row>_<col>$TC$lbtnBuy — taken from the HAR).
        if (rowIndex != null && cell.selectFirst("a, button, input, img") != null) {
            return ReceiveAction(derivedBuyTarget(rowIndex, colIndex))
        }
        return null
    }

    /** Text of the first inline alert('...') on the page — how the site reports results. */
    private fun extractAlertMessage(doc: Document): String? =
        doc.select("script:not([src])").asSequence()
            .mapNotNull { alertRegex.find(it.data())?.groupValues?.get(2) }
            .firstOrNull()
            ?.replace("\\'", "'")
            ?.replace("\\\"", "\"")
            ?.replace("\\n", "\n")
            ?.replace("\\\\", "\\")
            ?.trim()
            ?.ifEmpty { null }

    // ----------------------------------------------------------------------
    // GENERIC FORM POST
    // ----------------------------------------------------------------------

    private val navButtons = listOf(Fields.NEXT_WEEK_BTN, Fields.LAST_WEEK_BTN, Fields.TODAY_BTN)

    private suspend fun postForm(
        current: ReservationPage,
        eventTarget: String,
        overrides: Map<String, String>,
        clickedButton: String? = null,
        extraFields: Map<String, String> = emptyMap()
    ): ReservationPage = withClient {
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
            if (name == Fields.FILE_UPLOAD) return@forEach // handled below
            bodyBuilder.addFormDataPart(name, value)
        }
        extraFields.forEach { (name, value) -> bodyBuilder.addFormDataPart(name, value) }

        // Empty file part, matching the real request's untouched file input.
        bodyBuilder.addFormDataPart(
            Fields.FILE_UPLOAD, "",
            "".toRequestBody("application/octet-stream".toMediaType())
        )

        val request = Request.Builder()
            .url(reservationUrl)
            .header("Referer", reservationUrl)
            .header("Origin", baseUrl)
            .post(bodyBuilder.build())
            .build()

        val response = client.newCall(request).execute()
        val html = response.use { it.body?.string().orEmpty() }
        parseReservationPage(html)
    }

    // ----------------------------------------------------------------------
    // PARSING
    // ----------------------------------------------------------------------

    private val dayDateIdRegex = Regex("^body_rptFoodDiet_lblDayDate_(\\d+)$")

    private fun parseReservationPage(html: String): ReservationPage {
        val doc = Jsoup.parse(html, reservationUrl)

        // ---- Meal dropdown ("انتخاب نمایید" placeholder included) ----
        val mealSelect = doc.selectFirst("select[name='${Fields.MEAL}']")
            ?: throw SessionExpiredException()
        val mealOptions = mealSelect?.select("option")
            ?.map { it.text().trim() to (it.attr("value").ifEmpty { it.text() }) }
            ?: emptyList()
        val selectedMeal = mealSelect?.select("option[selected]")?.firstOrNull()?.attr("value")
            ?: mealOptions.firstOrNull { it.second == Fields.PLACEHOLDER_VALUE }?.second
            ?: Fields.PLACEHOLDER_VALUE

        // ---- Credit / balance ----
        val creditRaw = doc.getElementById(Fields.CREDIT_ELEMENT_ID)?.text()?.trim()
        val creditToman = creditRaw?.let { parseRialTextToTomanLabel(it) }

        // ---- Nav buttons ----
        val today = parseButtonState(doc, Fields.TODAY_BTN)
        val nextWeek = parseButtonState(doc, Fields.NEXT_WEEK_BTN)
        val lastWeek = parseButtonState(doc, Fields.LAST_WEEK_BTN)

        // ---- Days: discovered generically via lblDayDate_<N>, which is always
        // present no matter the day's state. ----
        val dayIndices = doc.select("span[id]")
            .mapNotNull { el -> dayDateIdRegex.find(el.attr("id"))?.groupValues?.get(1)?.toIntOrNull() }
            .distinct()
            .sorted()

        val days = dayIndices.map { i -> parseDay(doc, i) }

        return ReservationPage(
            fieldSnapshot = snapshotForm(doc),
            mealOptions = mealOptions,
            selectedMeal = selectedMeal,
            creditToman = creditToman,
            today = today,
            nextWeek = nextWeek,
            lastWeek = lastWeek,
            days = days,
            exchangeDialog = parseExchangeDialog(doc)
        )
    }

    private fun parseDay(doc: Document, i: Int): DayInfo {
        val dateLabel = doc.getElementById("body_rptFoodDiet_lblDayDate_$i")?.text()?.trim().orEmpty()
        val rawMessage = doc.getElementById("body_rptFoodDiet_lblMsg_$i")?.text()?.trim().orEmpty()
        val message = rawMessage.trim('(', ')', ' ', '\u200c').trim().ifEmpty { null }

        val selfLabelEl = doc.getElementById("body_rptFoodDiet_lblSelf_$i")
        val selfLabelText = selfLabelEl?.text()?.trim()

        val cafeteriaSelect = doc.getElementById("body_rptFoodDiet_dpSelf_$i")
        val cafeteriaFieldName = cafeteriaSelect?.attr("name")?.takeIf { it.isNotBlank() }
        val cafeteriaOptions = cafeteriaSelect?.select("option")
            ?.map { it.text().trim() to (it.attr("value").ifEmpty { it.text() }) }
            ?: emptyList()
        val selectedCafeteria = cafeteriaSelect?.select("option[selected]")?.firstOrNull()?.attr("value")
            ?: cafeteriaOptions.firstOrNull()?.second

        val noFoodEl = doc.getElementById("body_rptFoodDiet_dvNoFood_$i")
        val noFoodDefined = noFoodEl != null && noFoodEl.text().isNotBlank()

        val table = doc.getElementById("body_rptFoodDiet_grdDiet_$i")
        val dietOptions = table?.select("input[type=radio]")?.map { radio -> parseDietOption(table, radio) }
            ?: emptyList()

        val commentBtn = doc.getElementById("body_rptFoodDiet_btnComment_$i")
        val commentFieldName = commentBtn?.attr("name")?.takeIf { it.isNotBlank() }

        val headerDiv = doc.getElementById("body_rptFoodDiet_dvHeader_$i")
        val statusBadge = headerDiv?.classNames()?.firstNotNullOfOrNull { statusBadgeLabels[it] }

        val daySealText = doc.getElementById("body_rptFoodDiet_lblDaySeals_$i")
            ?.text()?.trim()?.ifEmpty { null }

        val hasSelf = !selfLabelText.isNullOrBlank()
        val hasSelect = cafeteriaFieldName != null
        val hasTable = dietOptions.isNotEmpty()
        val checkedOption = dietOptions.firstOrNull { it.checked }
        val hasExchangeAction = dietOptions.any {
            it.exchangeFieldName != null || it.cancelExchangeFieldName != null
        }

        val status = when {
            noFoodDefined -> DayStatus.NO_FOOD_DEFINED

            // Informational-only day (no cafeteria select, no diet table): either the
            // day is off-limits, or nothing was reserved for it at all.
            hasSelf && !hasSelect && !hasTable -> {
                if (containsAny("مجاز", message, selfLabelText)) {
                    DayStatus.NOT_ALLOWED
                } else {
                    DayStatus.NOT_RESERVED
                }
            }

            // Read-only history with a diet table (past reservation): received / not
            // received, told apart by the message text.
            hasSelf && hasTable -> {
                when {
                    containsAny("دریافت نشده", message) -> DayStatus.NOT_RECEIVED
                    containsAny("دریافت شده", message) -> DayStatus.RECEIVED

                    // If the site is still offering exchange, this is not a plain received day.
                    hasExchangeAction -> DayStatus.RESERVED

                    checkedOption?.disabled == true -> DayStatus.RECEIVED
                    else -> DayStatus.RESERVED
                }
            }

            // Cafeteria chosen but nothing chosen yet, still needs to pick a cafeteria.
            hasSelect && !hasTable -> DayStatus.SELECT_CAFETERIA

            // Cafeteria select is present alongside the diet table. A *disabled*
            // checked radio here does NOT mean "received" by itself — the deadline for
            // changing the diet may simply have passed while the reservation (and
            // possibly the cafeteria choice, or an exchange offer) is still active;
            // the real "received" / "not received" distinction only ever shows up via
            // the day's message text, exactly like the branch above. Treating disabled
            // as RECEIVED here used to hide the cafeteria dropdown and the exchange
            // controls on days like "( فقط امکان تغییر سلف می باشد )" — fixed.
            hasSelect && hasTable -> {
                when {
                    checkedOption == null -> DayStatus.SELECT_DIET
                    containsAny("دریافت نشده", message) -> DayStatus.NOT_RECEIVED
                    containsAny("دریافت شده", message) -> DayStatus.RECEIVED
                    else -> DayStatus.RESERVED
                }
            }

            else -> DayStatus.UNKNOWN
        }

        return DayInfo(
            index = i,
            dateLabel = dateLabel,
            message = message,
            statusBadge = statusBadge,
            status = status,
            selfLabel = selfLabelText,
            cafeteriaFieldName = cafeteriaFieldName,
            cafeteriaOptions = cafeteriaOptions,
            selectedCafeteria = selectedCafeteria,
            dietOptions = dietOptions,
            commentFieldName = commentFieldName,
            daySealText = daySealText
        )
    }

    private fun containsAny(needle: String, vararg texts: String?): Boolean =
        texts.any { it != null && it.contains(needle) }

    private fun parseDietOption(table: Element, radio: Element): DietOption {
        val name = radio.attr("name")
        val checked = radio.hasAttr("checked")
        val disabled = radio.hasAttr("disabled")
        val radioId = radio.attr("id")
        val labelEl = table.selectFirst("label[for='$radioId']")
        val rawText = labelEl?.text().orEmpty()
        val (foodName, priceRial) = parseDietLabelText(rawText)

        val row = radio.parents().firstOrNull { it.tagName() == "tr" }

        // Buttons are matched with `name$=…` (ends with) rather than `~=` because the
        // name attribute is one long ASP.NET id, not space-separated words.

        // The cancel button (an <input type="image"> whose name ends in btnCancel)
        // lives in the same row as the checked radio, when cancellation is allowed.
        val cancelBtn = row?.selectFirst("input[type=image][name\$=btnCancel]")
        val cancelFieldName = if (checked) cancelBtn?.attr("name")?.takeIf { it.isNotBlank() } else null

        // "درخواست تبادل با دانشجویان" — offered when the diet is locked (or otherwise
        // not directly cancellable) but the site still allows putting it up for
        // exchange. Lives in the same row as the checked radio.
        val exchangeBtn = row?.selectFirst("input[type=image][name\$=btnSellFood]")
        val exchangeFieldName = exchangeBtn?.attr("name")?.takeIf { it.isNotBlank() }
        val exchangeFoodId = exchangeBtn?.attr("attre")?.takeIf { it.isNotBlank() }

        // Once an exchange request has been placed, the site swaps btnSellFood for
        // btnCancelSellFood in the same spot — "انصراف از تبادل غذا".
        val cancelExchangeBtn = row?.selectFirst("input[type=image][name\$=btnCancelSellFood]")
        val cancelExchangeFieldName = cancelExchangeBtn?.attr("name")?.takeIf { it.isNotBlank() }

        return DietOption(
            fieldName = name,
            label = foodName,
            priceRial = priceRial,
            priceToman = priceRial?.let { formatRialAsToman(it) },
            checked = checked,
            disabled = disabled,
            cancelFieldName = cancelFieldName,
            exchangeFieldName = exchangeFieldName,
            cancelExchangeFieldName = cancelExchangeFieldName,
            exchangeFoodId = exchangeFoodId
        )
    }

    /**
     * Splits a diet radio's label text (e.g. "چلو کباب کوبیده -  (کالری : 1050) ( قیمت : 160000 ریال)")
     * into the food name (calories dropped entirely, per requirements) and the Rial
     * price. Both "قیمت" and "قیمت" spelling variants seen on the site are handled,
     * as is the optional trailing "ریال" unit and the presence/absence of a "-" separator.
     */
    private fun parseDietLabelText(rawText: String): Pair<String, Long?> {
        val priceMatch = dietPriceRegex.find(rawText)
        val price = priceMatch?.groupValues?.get(2)
            ?.replace(",", "")
            ?.replace("\u066c", "")
            ?.let { normalizePersianDigits(it) }
            ?.toLongOrNull()

        // Name = everything before the first "(" (calorie/price parenthetical),
        // with a trailing dash/space trimmed off.
        val name = rawText.substringBefore("(").trim().trimEnd('-', ' ').trim()

        return name to price
    }

    /** Matches the price in a diet label; "قیمت" is spelled with either the Persian (ی) or Arabic (ي) yeh. */
    private val dietPriceRegex =
        Regex("(\u0642\u06cc\u0645\u062a|\u0642\u064a\u0645\u062a)\\s*[:\uff1a]?\\s*([0-9\u06f0-\u06f9,\u066c]+)")

    private fun normalizePersianDigits(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            sb.append(
                when (c) {
                    in '\u06F0'..'\u06F9' -> ('0' + (c - '\u06F0'))
                    in '\u0660'..'\u0669' -> ('0' + (c - '\u0660'))
                    else -> c
                }
            )
        }
        return sb.toString()
    }

    /** e.g. "12,510,000" (Rial, as shown on the site) -> "1,251,000T" (Toman). */
    private fun parseRialTextToTomanLabel(rialText: String): String? {
        val digitsOnly = normalizePersianDigits(rialText.replace(",", "").replace("\u066c", "").trim())
        val rial = digitsOnly.toLongOrNull() ?: return null
        return formatRialAsToman(rial)
    }

    private fun formatRialAsToman(rial: Long): String {
        val toman = rial / 10
        return String.format(Locale.US, "%,d", toman) + "T"
    }

    /**
     * A nav button (Today / Next week / Previous week) can be: absent entirely,
     * present but disabled, or present and clickable. We treat only the last case as
     * usable.
     */
    private fun parseButtonState(doc: Document, fieldName: String): ButtonState {
        val btn = doc.selectFirst("input[name='$fieldName']") ?: return ButtonState(exists = false, isUsable = false)
        val disabled = btn.hasAttr("disabled")
        return ButtonState(exists = true, isUsable = !disabled)
    }

    /**
     * Parses the "تبادل غذا" (food exchange) modal, if it's present in this response.
     * The modal's controls (`rbList`, `dpSelectSelf`, `dpFoodForExchange`,
     * `txtSearchStuNum`, `dvChangeFood`, `dvChangeFoodWidthStudent`,
     * `lblDestStudent`) are page-level, singleton controls — there's exactly one
     * modal, regardless of which day/option opened it, so we just look for `rbList`
     * to decide whether the dialog is currently showing.
     */
    private fun parseExchangeDialog(doc: Document): ExchangeDialogData? {
        val radios = doc.select("input[name='${Fields.EXCHANGE_TYPE}']")
        if (radios.isEmpty()) return null

        val types = radios.map { radio ->
            val id = radio.attr("id")
            val label = doc.selectFirst("label[for='$id']")?.text()?.trim().orEmpty()
            label to radio.attr("value")
        }
        val selectedType = radios.firstOrNull { it.hasAttr("checked") }?.attr("value")
            ?: types.firstOrNull()?.second.orEmpty()

        val selfSelect = doc.getElementById("dpSelectSelf")
        val selfOptions = selfSelect?.select("option")?.map { it.text().trim() to it.attr("value") } ?: emptyList()
        val selectedSelf = selfSelect?.select("option[selected]")?.firstOrNull()?.attr("value")
            ?: selfOptions.firstOrNull()?.second

        val foodSelect = doc.getElementById("dpFoodForExchange")
        val foodOptions = foodSelect?.select("option")?.map { it.text().trim() to it.attr("value") } ?: emptyList()
        val selectedFood = foodSelect?.select("option[selected]")?.firstOrNull()?.attr("value")
            ?: foodOptions.firstOrNull()?.second

        val changeFoodDiv = doc.getElementById("dvChangeFood")
        val showChangeFoodFields = changeFoodDiv != null && !isHidden(changeFoodDiv)

        val studentDiv = doc.getElementById("dvChangeFoodWidthStudent")
        val showStudentSearchFields = studentDiv != null && !isHidden(studentDiv)

        val destLabel = doc.getElementById("body_lblDestStudent")?.text()?.trim()?.ifEmpty { null }
        val studentNumber = doc.getElementById("body_txtSearchStuNum")?.attr("value")?.ifEmpty { null }

        return ExchangeDialogData(
            exchangeTypes = types,
            selectedExchangeType = selectedType,
            selfOptions = selfOptions,
            selectedSelf = selectedSelf,
            foodOptions = foodOptions,
            selectedFood = selectedFood,
            showChangeFoodFields = showChangeFoodFields,
            showStudentSearchFields = showStudentSearchFields,
            studentNumber = studentNumber,
            destStudentLabel = destLabel
        )
    }

    private fun isHidden(el: Element): Boolean {
        val style = el.attr("style").replace(" ", "").lowercase()
        return style.contains("display:none")
    }

    /**
     * Generic ASP.NET-postback-style form snapshot: every hidden/text input's value,
     * every select's currently-selected option, every checked radio/checkbox. Submit
     * and image buttons are deliberately excluded (they're added back explicitly only
     * when "clicked"); the file input is sent separately as an empty file part.
     */
    private fun snapshotForm(doc: Document): Map<String, String> {
        val result = LinkedHashMap<String, String>()

        doc.select("form input").forEach { input: Element ->
            val name = input.attr("name")
            if (name.isBlank()) return@forEach
            when (input.attr("type").lowercase().ifEmpty { "text" }) {
                "submit", "button", "image", "file" -> return@forEach
                "checkbox", "radio" -> if (input.hasAttr("checked")) result[name] = input.attr("value")
                else -> result[name] = input.attr("value")
            }
        }
        doc.select("form select").forEach { select: Element ->
            val name = select.attr("name")
            if (name.isBlank()) return@forEach
            val selected = select.select("option[selected]").firstOrNull()
                ?: select.select("option").firstOrNull()
            result[name] = selected?.attr("value").orEmpty()
        }
        doc.select("form textarea").forEach { area: Element ->
            val name = area.attr("name")
            if (name.isBlank()) return@forEach
            result[name] = area.text()
        }

        return result
    }

    // ----------------------------------------------------------------------
    // HTTP WRAPPERS
    // ----------------------------------------------------------------------

    private suspend fun <T> withClient(block: () -> T): T =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { block() }

    private val htmlAccept =
        "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp," +
        "image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7"
    private val imageAccept = "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8"

    private fun get(url: String, referer: String? = null, accept: String = htmlAccept): Response {
        val req = Request.Builder()
            .url(url)
            .header("Accept", accept)
            .apply { if (referer != null) header("Referer", referer) }
            .get()
            .build()
        return client.newCall(req).execute()
    }

    // ----------------------------------------------------------------------
    // PUBLIC DATA CLASSES
    // ----------------------------------------------------------------------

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

    data class LoginPageData(val captchaImage: ByteArray?)

    sealed class LoginResult {
        object Success : LoginResult()
        data class Failure(val message: String) : LoginResult()
    }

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
}
class SessionExpiredException :
    IllegalStateException("BuyFood form not found (session expired?)")