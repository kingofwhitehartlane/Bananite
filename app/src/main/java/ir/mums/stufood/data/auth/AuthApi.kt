package ir.mums.stufood.data.auth

import ir.mums.stufood.data.net.StufoodEndpoints
import ir.mums.stufood.data.net.StufoodHttp
import ir.mums.stufood.data.session.StufoodSession
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.jsoup.Jsoup

/** Login page, captcha, login call, and the student's display name. */
class AuthApi(
    private val http: StufoodHttp,
    private val session: StufoodSession
) {

    suspend fun fetchLoginPage(): LoginPageData = http.io {
        val loginUrl = StufoodEndpoints.LOGIN_PAGE
        val response = http.get(loginUrl)
        val html = response.use { it.body?.string().orEmpty() }
        val doc = Jsoup.parse(html, loginUrl)

        // absUrl() resolves relative paths ("Captcha.ashx", "/x/y.png", "../z") against the
        // page URL and returns "" when the element or its src is missing. In that case we
        // must not request anything: the old code built "$baseUrl/" + "" and downloaded the
        // site's home page, then tried to decode that HTML as an image.
        val captchaSrc = (doc.selectFirst("#imgCaptcha") ?: doc.selectFirst("#body_imgCaptcha"))
            ?.absUrl("src").orEmpty()

        val captchaBytes: ByteArray? = if (captchaSrc.isNotEmpty()) {
            try {
                http.get(captchaSrc, accept = StufoodHttp.IMAGE_ACCEPT)
                    .use { if (it.isSuccessful) it.body?.bytes() else null }
            } catch (_: Exception) { null }
        } else null

        LoginPageData(captchaImage = captchaBytes)
    }

    suspend fun login(username: String, password: String, captcha: String): LoginResult = http.io {
        // Safely build JSON payload using org.json.JSONObject to handle escaping automatically
        val jsonPayload = JSONObject().apply {
            put("username", username)
            put("password", password)
            put("captcha", captcha)
        }.toString()

        val mediaType = "application/json; charset=utf-8".toMediaType()
        val body = jsonPayload.toRequestBody(mediaType)

        val request = Request.Builder()
            .url(StufoodEndpoints.LOGIN_AJAX)
            .header("Content-Type", "application/json; charset=utf-8")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", StufoodEndpoints.LOGIN_PAGE)
            .header("Origin", StufoodEndpoints.BASE)
            .header("Accept", "*/*")
            .post(body)
            .build()

        val response = http.client.newCall(request).execute()
        val responseText = response.use { it.body?.string().orEmpty() }

        parseLoginResponse(responseText).also { result ->
            if (result is LoginResult.Success) session.markAuthenticated()
        }
    }

    /** Full name shown on the student's main page (#body_lblFullname). Null if not logged in / not found. */
    suspend fun fetchStudentFullName(): String? = http.io {
        val response = http.get(StufoodEndpoints.MAIN_STUDENT)
        val html = response.use { it.body?.string().orEmpty() }
        val doc = Jsoup.parse(html, StufoodEndpoints.MAIN_STUDENT)
        val name = doc.getElementById("body_lblFullname")?.text()?.trim()?.takeIf { it.isNotEmpty() }
        if (name != null) session.cacheStudentName(name)
        name
    }

    /**
     * The endpoint replies with an ASP.NET-style AJAX envelope, e.g.
     * `{"d":{"Key":false,"Value":"ERROR MESSAGE HERE"}}`. We only ever want to show
     * the person the human-readable `Value` — never the surrounding JSON — and we
     * fall back to a generic message if the shape doesn't match what we expect (site
     * change, empty body, etc.) rather than leaking raw JSON/text into the UI.
     */
    private fun parseLoginResponse(responseText: String): LoginResult {
        val d = try {
            JSONObject(responseText).optJSONObject("d")
        } catch (_: Exception) {
            null
        }

        val key = d?.optBoolean("Key", false) ?: false
        if (key) return LoginResult.Success

        val value = d?.optString("Value")?.trim()
        val message = if (!value.isNullOrEmpty()) value else "Login failed. Please check your credentials and try again."
        return LoginResult.Failure(message)
    }
}
