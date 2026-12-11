package ir.mums.stufood.data.html

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Generic ASP.NET-postback-style form snapshot: every hidden/text input's value,
 * every select's currently-selected option, every checked radio/checkbox. Submit
 * and image buttons are deliberately excluded (they're added back explicitly only
 * when "clicked"); file inputs are sent separately by the caller.
 *
 * Shared by the old reservation page and the buy-food page, which are both classic
 * WebForms pages that resend the whole form on every postback.
 */
internal fun snapshotForm(doc: Document): Map<String, String> {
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
