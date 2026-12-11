package ir.mums.stufood.data.buyfood

import android.util.Log
import ir.mums.stufood.data.net.StufoodEndpoints
import ir.mums.stufood.data.net.StufoodHttp
import okhttp3.FormBody
import okhttp3.Request

/**
 * Talks to BuyFood.aspx.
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
class BuyFoodApi(private val http: StufoodHttp) {

    suspend fun fetchBuyFoodPage(): BuyFoodPage = http.io {
        val html = http.get(StufoodEndpoints.BUY_FOOD, referer = StufoodEndpoints.MAIN_STUDENT).use { resp ->
            Log.d("StufoodRepo", "BuyFood GET -> HTTP ${resp.code}, ended at ${resp.request.url.encodedPath}")
            if (!resp.isSuccessful) throw IllegalStateException("BuyFood HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
        BuyFoodParser.parseBuyFoodPage(html)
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
    ): BuyFoodPage = http.io {
        val fields = LinkedHashMap(current.fieldSnapshot)
        fields["__EVENTTARGET"] = eventTarget
        fields["__EVENTARGUMENT"] = eventArgument
        overrides.forEach { (k, v) -> fields[k] = v }

        val body = FormBody.Builder()
        fields.forEach { (k, v) -> body.add(k, v) }
        extra.forEach { (k, v) -> body.add(k, v) }

        val request = Request.Builder()
            .url(StufoodEndpoints.BUY_FOOD)
            .header("Referer", StufoodEndpoints.BUY_FOOD)
            .header("Origin", StufoodEndpoints.BASE)
            .post(body.build())
            .build()

        val response = http.client.newCall(request).execute()
        val html = response.use {
            Log.d("StufoodRepo", "BuyFood POST target='$eventTarget' -> HTTP ${it.code}")
            if (!it.isSuccessful) throw IllegalStateException("HTTP ${it.code}")
            it.body?.string().orEmpty()
        }
        BuyFoodParser.parseBuyFoodPage(html)
    }
}
