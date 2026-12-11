package ir.mums.stufood.util

import java.util.Locale

/** The site shows Rial; the app shows Toman (1 Toman = 10 Rial). */
object Money {

    /** e.g. 160000 (Rial) -> "16,000T". */
    fun formatRialAsToman(rial: Long): String =
        String.format(Locale.US, "%,d", rial / 10) + "T"

    /** e.g. "12,510,000" (Rial, as shown on the site) -> "1,251,000T". Null if not a number. */
    fun parseRialTextToTomanLabel(rialText: String): String? {
        val digitsOnly = normalizePersianDigits(
            rialText.replace(",", "").replace("\u066c", "").trim()
        )
        val rial = digitsOnly.toLongOrNull() ?: return null
        return formatRialAsToman(rial)
    }
}
