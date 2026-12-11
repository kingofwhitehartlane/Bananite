package ir.mums.stufood.util

/** Converts Persian (۰-۹) and Arabic-Indic (٠-٩) digits to ASCII; other characters pass through. */
fun normalizePersianDigits(s: String): String {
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
