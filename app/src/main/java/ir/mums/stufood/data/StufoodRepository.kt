package ir.mums.stufood.data

import android.content.Context
import android.util.Log
import ir.mums.stufood.data.auth.AuthApi
import ir.mums.stufood.data.auth.LoginPageData
import ir.mums.stufood.data.auth.LoginResult
import ir.mums.stufood.data.buyfood.BuyFoodApi
import ir.mums.stufood.data.buyfood.BuyFoodPage
import ir.mums.stufood.data.buyfood.ExchangeableFood
import ir.mums.stufood.data.legacy.LegacyReservationApi
import ir.mums.stufood.data.net.StufoodEndpoints
import ir.mums.stufood.data.net.StufoodHttp
import ir.mums.stufood.data.reservation.DayFoodsResult
import ir.mums.stufood.data.reservation.NewDayFoodsLookup
import ir.mums.stufood.data.reservation.NewReservationApi
import ir.mums.stufood.data.session.StufoodSession
import ir.mums.stufood.util.JalaliDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    private val suspicions = Channel<Unit>(Channel.CONFLATED)
    private val http = StufoodHttp(cookieJar, context) { suspicions.trySend(Unit) }
    private val session = StufoodSession(cookieJar)
    private val jar = cookieJar
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val auth = AuthApi(http, session)
    private val buyFood = BuyFoodApi(http)

    /** The redesigned reservation menu (NewReserveFood.aspx). */
    val reservation = NewReservationApi(http)

    /** The old reservation menu (StudentReserveFood.aspx). LEGACY-REMOVAL: see docs/REMOVING_LEGACY_RESERVATION.md */
    val legacyReservation = LegacyReservationApi(http)

    private val dayFoods = NewDayFoodsLookup(reservation)

    init {
        SessionSignals.listener = { requestSessionCheck() }
        scope.launch { for (ignored in suspicions) verifySession() }
    }

    // ---- session ----

    val studentName: StateFlow<String?> get() = session.studentName
    val sessionEpoch: StateFlow<Int> get() = session.sessionEpoch

    fun isLoggedIn(): Boolean = session.isLoggedIn()
    fun clearSession() = session.clear()

    val sessionExpired: StateFlow<Boolean> get() = session.expired
    fun acknowledgeSessionExpired() = session.acknowledgeExpired()

    /** Asks for a session check in the background (app resumed, a reply looked wrong, ...). */
    fun requestSessionCheck() {
        suspicions.trySend(Unit)
    }

    private suspend fun verifySession() {
        if (!session.isAuthenticated) return
        val epoch = session.sessionEpoch.value
        val gone = try {
            !jar.hasSessionFor(StufoodEndpoints.HOST) || auth.isSessionGone()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("StufoodRepo", "Session check failed", e)   // offline etc.: stay logged in
            false
        }
        if (gone) session.expire(epoch)
    }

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

    /** The credit balance, read from the reservation page. Null if the page doesn't show it. */
    suspend fun fetchCredit(): String? = withContext(Dispatchers.IO) { reservation.fetchShell().creditToman }

    // ---- menu lookup used by the buy-food auto search (reads the NEW reservation menu) ----

    suspend fun fetchDayFoods(date: JalaliDate, mealLabel: String, preferredSelf: String): DayFoodsResult =
        dayFoods.fetchDayFoods(date, mealLabel, preferredSelf)
}
