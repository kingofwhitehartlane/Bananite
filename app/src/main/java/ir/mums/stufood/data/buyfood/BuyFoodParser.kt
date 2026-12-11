package ir.mums.stufood.data.buyfood

import android.util.Log
import ir.mums.stufood.data.SessionExpiredException
import ir.mums.stufood.data.html.snapshotForm
import ir.mums.stufood.data.net.StufoodEndpoints
import ir.mums.stufood.util.normalizePersianDigits
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** Turns BuyFood.aspx HTML into [BuyFoodPage]. Pure: no network. */
internal object BuyFoodParser {

    fun parseBuyFoodPage(html: String, finalUrl: String = StufoodEndpoints.BUY_FOOD): BuyFoodPage {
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
}
