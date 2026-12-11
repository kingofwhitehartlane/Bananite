package ir.mums.stufood.data

import android.content.Context
import ir.mums.stufood.data.auth.AuthApi
import ir.mums.stufood.data.auth.LoginPageData
import ir.mums.stufood.data.auth.LoginResult
import ir.mums.stufood.data.buyfood.BuyFoodApi
import ir.mums.stufood.data.buyfood.BuyFoodPage
import ir.mums.stufood.data.buyfood.ExchangeableFood
import ir.mums.stufood.data.legacy.DayFoodsResult
import ir.mums.stufood.data.legacy.LegacyDayFoodsLookup
import ir.mums.stufood.data.legacy.LegacyReservationApi
import ir.mums.stufood.data.net.StufoodHttp
import ir.mums.stufood.data.reservation.NewReservationApi
import ir.mums.stufood.data.session.StufoodSession
import ir.mums.stufood.util.JalaliDate
import kotlinx.coroutines.flow.StateFlow

/**
 * Entry point to everything stufood.mums.ac.ir.
 *
 * This class used to hold all of the site code (1,400+ lines). It is now a thin facade
 * that wires together one small API class per area of the site, all sharing a single
 * HTTP client and a single login session:
 *
 *  - [session]            who is logged in ([StufoodSession])
 *  - [AuthApi]            login page, captcha, login, student name
 *  - [reservation]        the NEW reservation menu (JSON endpoints) — what the app opens by default
 *  - [legacyReservation]  the OLD reservation page (WebForms postbacks) — still reachable on the site
 *  - [BuyFoodApi]         BuyFood.aspx
 *
 * Callers that only need the long-standing operations (login, buy food, ...) keep using
 * the methods below; the two reservation menus talk to their own API object directly.
 */
class StufoodRepository(
    cookieJar: InMemoryCookieJar,
    context: Context
) {
    private val http = StufoodHttp(cookieJar, context)
    private val session = StufoodSession(cookieJar)

    private val auth = AuthApi(http, session)
    private val buyFood = BuyFoodApi(http)

    /** The redesigned reservation menu (NewReserveFood.aspx). */
    val reservation = NewReservationApi(http)

    /** The old reservation menu (StudentReserveFood.aspx). LEGACY-REMOVAL: see docs/REMOVING_LEGACY_RESERVATION.md */
    val legacyReservation = LegacyReservationApi(http)

    private val legacyDayFoods = LegacyDayFoodsLookup(legacyReservation)   // LEGACY-REMOVAL

    // ---- session ----

    val studentName: StateFlow<String?> get() = session.studentName
    val sessionEpoch: StateFlow<Int> get() = session.sessionEpoch

    fun isLoggedIn(): Boolean = session.isLoggedIn()
    fun clearSession() = session.clear()

    // ---- auth ----

    suspend fun fetchLoginPage(): LoginPageData = auth.fetchLoginPage()
    suspend fun login(username: String, password: String, captcha: String): LoginResult =
        auth.login(username, password, captcha)
    suspend fun fetchStudentFullName(): String? = auth.fetchStudentFullName()

    // ---- buy food ----

    suspend fun fetchBuyFoodPage(): BuyFoodPage = buyFood.fetchBuyFoodPage()
    suspend fun searchBuyFood(current: BuyFoodPage, date: String, mealValue: String): BuyFoodPage =
        buyFood.searchBuyFood(current, date, mealValue)
    suspend fun receiveFood(current: BuyFoodPage, row: ExchangeableFood): BuyFoodPage? =
        buyFood.receiveFood(current, row)

    // ---- menu lookup used by the buy-food auto search (reads the OLD page) ----
    // LEGACY-REMOVAL: re-implement on the new API before deleting data/legacy (see docs).

    suspend fun fetchDayFoods(date: JalaliDate, mealLabel: String, preferredSelf: String): DayFoodsResult =
        legacyDayFoods.fetchDayFoods(date, mealLabel, preferredSelf)
}
