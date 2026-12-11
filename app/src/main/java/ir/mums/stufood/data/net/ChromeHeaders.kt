package ir.mums.stufood.data.net

import android.content.Context
import android.webkit.WebSettings
import java.util.Locale

/**
 * What a stock, up-to-date Chrome on Android sends with every request. The site is
 * happier (and so are its logs) when the app looks like the browser it replaces.
 */
internal object ChromeHeaders {

    /** Fallback ONLY for devices with no usable WebView. Keep roughly current. */
    private const val FALLBACK_CHROME_MAJOR = "143"

    fun build(context: Context): List<Pair<String, String>> {
        val major = webViewChromeMajor(context) ?: FALLBACK_CHROME_MAJOR
        val tablet = context.resources.configuration.smallestScreenWidthDp >= 600

        // Chrome 110+ "reduced" UA: Android frozen at 10, model replaced by "K",
        // minor frozen at 0.0.0 — identical on every default Chrome phone.
        // Android tablets omit the "Mobile" token (and report ?0 below).
        val ua = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/$major.0.0.0 " +
            (if (tablet) "" else "Mobile ") + "Safari/537.36"

        return listOf(
            "User-Agent" to ua,
            // Low-entropy client hints: Chrome sends these on every HTTPS request.
            // The GREASE brand rotates per Chrome version; this is a fixed,
            // plausible stand-in, not an exact match for every major.
            "Sec-CH-UA" to
                "\"Chromium\";v=\"$major\", \"Not;A=Brand\";v=\"99\", \"Google Chrome\";v=\"$major\"",
            "Sec-CH-UA-Mobile" to (if (tablet) "?0" else "?1"),
            "Sec-CH-UA-Platform" to "\"Android\"",
            "Accept-Language" to acceptLanguage()
        )
    }

    /** Chrome echoes the phone's language, e.g. "fa-IR,fa;q=0.9,en-US;q=0.8,en;q=0.7". */
    private fun acceptLanguage(): String {
        val l = Locale.getDefault()
        val tag = l.toLanguageTag()
        val lang = l.language
        return if (lang == "en") "$tag,en;q=0.9" else "$tag,$lang;q=0.9,en-US;q=0.8,en;q=0.7"
    }

    /** WebView is Chromium and store-updated, so its UA carries a current major. */
    private fun webViewChromeMajor(context: Context): String? = try {
        Regex("""Chrome/(\d+)""")
            .find(WebSettings.getDefaultUserAgent(context))
            ?.groupValues?.get(1)
    } catch (t: Throwable) {
        null
    }
}
