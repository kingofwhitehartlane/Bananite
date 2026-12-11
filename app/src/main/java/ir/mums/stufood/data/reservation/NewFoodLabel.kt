package ir.mums.stufood.data.reservation

import ir.mums.stufood.util.normalizePersianDigits

/**
 * Splits the site's food label into the food name and its price.
 *
 * The label looks like (`<br/>` is literal markup inside the JSON string):
 * `چلو خورشت قورمه سبزی - ظرف 3 - <br/> (کالري : 1300) ( قيمت : 440000 ريال)`
 *
 * The part before the `<br/>` is the name — it can legitimately contain " - ظرف 3"
 * (the container size), so only the *trailing* separator dash is trimmed. Calories are
 * intentionally dropped, like in the old menu.
 */
internal object NewFoodLabel {

    private val BR = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)

    // "قیمت" is spelled with either the Persian (ی) or the Arabic (ي) yeh on this site.
    private val PRICE = Regex(
        "(?:\u0642\u06cc\u0645\u062a|\u0642\u064a\u0645\u062a)\\s*[:\uff1a]?\\s*([0-9\u06f0-\u06f9\u0660-\u0669,\u066c]+)"
    )

    fun parse(raw: String): Pair<String, Long?> {
        val name = raw.split(BR, limit = 2)[0]
            .trim()
            .trimEnd('-', ' ')
            .trim()

        val price = PRICE.find(raw)?.groupValues?.get(1)
            ?.replace(",", "")
            ?.replace("\u066c", "")
            ?.let { normalizePersianDigits(it) }
            ?.toLongOrNull()

        return name to price
    }
}
