package ir.mums.stufood.util

/** The one place that says what counts as "low credit". Labels look like "1,251,000T". */
object LowCredit {
    private const val LIMIT_TOMAN = 50_000L

    private fun toman(label: String?): Long? =
        label?.replace(",", "")?.removeSuffix("T")?.trim()?.toLongOrNull()

    /** 50,000T or below: drives both the notification and the red pill and card. */
    fun isLow(label: String?): Boolean = toman(label)?.let { it <= LIMIT_TOMAN } ?: false
}
