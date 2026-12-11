package ir.mums.stufood.data.reservation

import ir.mums.stufood.data.SessionExpiredException
import ir.mums.stufood.data.net.StufoodEndpoints
import ir.mums.stufood.util.Money
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/** Reads the static HTML of NewReserveFood.aspx. Pure: no network. */
internal object NewReservationShellParser {

    /** @throws SessionExpiredException when the meal dropdown is missing (we got the login page). */
    fun parse(html: String): NewReservationShell {
        val doc = Jsoup.parse(html, StufoodEndpoints.NEW_RESERVATION)

        val mealSelect = doc.getElementById("dpFoodMeal") ?: throw SessionExpiredException()
        val meals = mealSelect.select("option").mapNotNull { opt ->
            val id = opt.attr("value").trim().toIntOrNull() ?: return@mapNotNull null
            if (id <= 0) null else NewMeal(id, opt.text().trim())   // 0 = "انتخاب نمایید" placeholder
        }

        return NewReservationShell(
            meals = meals,
            studentLabel = doc.getElementById("lblStuName")?.text()?.trim()?.ifEmpty { null },
            creditToman = doc.getElementById("lblStuCredit")?.text()?.trim()
                ?.let { Money.parseRialTextToTomanLabel(it) },
            commentSubjects = options(doc, "dpSubject"),
            exchangeTypes = exchangeTypes(doc)
        )
    }

    private fun options(doc: Document, selectId: String): List<NewOption> =
        doc.getElementById(selectId)?.select("option").orEmpty().mapNotNull { opt ->
            val id = opt.attr("value").trim().toIntOrNull() ?: return@mapNotNull null
            if (id <= 0) null else NewOption(id, opt.text().trim())
        }

    private fun exchangeTypes(doc: Document): List<NewExchangeType> {
        val parsed = doc.select("#rbList input[type=radio]").mapNotNull { radio ->
            val code = radio.attr("value").trim().toIntOrNull() ?: return@mapNotNull null
            val label = doc.selectFirst("label[for=${radio.id()}]")?.text()?.trim().orEmpty()
            if (label.isEmpty()) null else NewExchangeType(code, label)
        }
        return parsed.ifEmpty { NewExchangeType.DEFAULTS }
    }
}
