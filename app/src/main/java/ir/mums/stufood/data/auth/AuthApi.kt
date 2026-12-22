package ir.mums.stufood.data.auth

import android.util.Log
import ir.mums.stufood.data.net.StufoodEndpoints
import ir.mums.stufood.data.net.SessionProbe
import ir.mums.stufood.data.net.StufoodHttp
import ir.mums.stufood.data.session.StufoodSession
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URI

/**
 * Login page, captcha, login call, and the student's display name.
 *
 * Two ways to log in, tried in this order:
 *  1. the AJAX page method [StufoodEndpoints.LOGIN_AJAX], which the app has always used;
 *  2. only if that answers with something that is not its JSON envelope (method renamed,
 *     server error ...): the same form postback the login page's own button performs. Every
 *     name it needs (form action, inputs, button) is read from the page by [LoginPageParser];
 *     nothing is baked in, and if something cannot be found it says what, in the log.
 */
class AuthApi(
    private val http: StufoodHttp,
    private val session: StufoodSession
) {

    /** The login page as last fetched; the postback fallback is built from it. */
    @Volatile
    private var loginPage: LoginPage? = null


    suspend fun fetchLoginPage(): LoginPageData = http.io { loadLoginPage() }

    private fun loadLoginPage(): LoginPageData {
        val loginUrl = StufoodEndpoints.LOGIN_PAGE
        loginPage = null
        val response = http.get(loginUrl)
        val code = response.code
        val endedAt = response.request.url.encodedPath
        val html = response.use { it.body?.string().orEmpty() }

        // Everything is read from the page the site just served (see LoginPageParser): the
        // captcha URL is resolved against the page, and when it is missing we must not request
        // anything. The old code once built "$base/" + "" and tried to decode the home page as
        // an image.
        val page = LoginPageParser.parse(html, loginUrl)
        loginPage = page

        if (code !in 200..299) {
            Log.w(TAG, "Login page: HTTP $code (ended at $endedAt), ${html.length} chars")
            return LoginPageData(null, "The login page answered HTTP $code. $SEE_LOG")
        }
        if (page.captchaSrc.isEmpty()) {
            Log.w(
                TAG,
                "Login page has no captcha image: HTTP $code, ended at $endedAt, ${html.length} chars, " +
                    "title='${Jsoup.parse(html).title().take(80)}', found: ${page.describe()}"
            )
            return LoginPageData(null, "The login page has no captcha image. The site may have changed. $SEE_LOG")
        }
        val stillMissing = page.missing()
        if (stillMissing.isNotEmpty()) {
            // Not fatal here (the AJAX login does not need the form), but it is exactly what a
            // bug report about a failing login will need.
            Log.w(TAG, "Login page is missing: $stillMissing. Found: ${page.describe()}")
        }

        return downloadCaptcha(page.captchaSrc, referer = loginUrl)
    }

    private fun downloadCaptcha(src: String, referer: String): LoginPageData {
        return try {
            // A browser sends the page it is on as Referer when it loads an <img>.
            http.get(src, referer = referer, accept = StufoodHttp.IMAGE_ACCEPT).use { r ->
                val type = r.header("Content-Type").orEmpty()
                val bytes = if (r.isSuccessful) r.body?.bytes() else null
                when {
                    bytes == null -> {
                        Log.w(TAG, "Captcha image: HTTP ${r.code}, content-type '$type' (${src.substringBefore('?')})")
                        LoginPageData(null, "The captcha image couldn't be downloaded (HTTP ${r.code}). $SEE_LOG")
                    }
                    else -> {
                        // Not rejected: the decoder has the last word. But it is the thing to
                        // look at when the captcha shows as "Failed to load".
                        if (!type.startsWith("image/", ignoreCase = true)) {
                            Log.w(TAG, "Captcha image has content-type '$type', ${bytes.size} bytes")
                        }
                        LoginPageData(bytes)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Captcha image download failed", e)
            LoginPageData(null, "The captcha image couldn't be downloaded. $SEE_LOG")
        }
    }

    suspend fun login(username: String, password: String, captcha: String): LoginResult = http.io {
        val secrets = listOf(username, password, captcha)
        // null = the reply was not the {"d":{"Key":..,"Value":..}} envelope at all (method
        // renamed, server error, an HTML page ...). That is NOT the same as "wrong password".
        val result = loginViaAjax(username, password, captcha, secrets)
            ?: loginViaPostback(username, password, captcha, secrets)
        if (result is LoginResult.Success) session.markAuthenticated()
        result
    }

    private fun loginViaAjax(
        username: String,
        password: String,
        captcha: String,
        secrets: List<String>
    ): LoginResult? {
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
        val code = response.code
        val responseText = response.use { it.body?.string().orEmpty() }

        return parseLoginResponse(code, responseText, secrets)
    }

    /**
     * The login page's own button: post the whole form (ViewState and all) with the typed
     * values and the login button "clicked", then follow the redirect. Success means we
     * ended up on the student's main page. Always returns a result (never null): it is the
     * last resort, and every failure leaves what was found in the log.
     */
    private fun loginViaPostback(
        username: String,
        password: String,
        captcha: String,
        secrets: List<String>
    ): LoginResult {
        val page = loginPage
        val userField = page?.userField
        val passwordField = page?.passwordField
        val captchaField = page?.captchaField
        val button = page?.button
        if (page == null || userField == null || passwordField == null || captchaField == null || button == null) {
            Log.w(
                TAG,
                "Form login not possible: " +
                    (page?.let { "missing ${it.missing()}. Found: ${it.describe()}" } ?: "the login page was not loaded")
            )
            return LoginResult.Failure(UNEXPECTED_REPLY_MESSAGE)
        }

        val fields = LinkedHashMap(page.fields)
        // The WebForms postback protocol itself, not a site detail.
        button.eventTarget?.let {
            fields["__EVENTTARGET"] = it
            fields["__EVENTARGUMENT"] = ""
        }
        button.submitName?.let { fields[it] = button.submitValue }
        fields[userField] = username
        fields[passwordField] = password
        fields[captchaField] = captcha

        val body = FormBody.Builder().also { b -> fields.forEach { (k, v) -> b.add(k, v) } }.build()
        val request = Request.Builder()
            .url(page.formAction)
            .header("Accept", StufoodHttp.HTML_ACCEPT)
            .header("Referer", StufoodEndpoints.LOGIN_PAGE)
            .header("Origin", StufoodEndpoints.BASE)
            .post(body)
            .build()

        return http.client.newCall(request).execute().use { response ->
            // OkHttp follows the redirect; response.request is the one that produced this reply.
            val landedOn = response.request.url.encodedPath
            val code = response.code
            val html = response.body?.string().orEmpty()

            if (landedOn.equals(MAIN_STUDENT_PATH, ignoreCase = true)) {
                Log.w(TAG, "Logged in through the form postback because the AJAX login did not answer as expected.")
                return@use LoginResult.Success
            }

            val back = LoginPageParser.parse(html, StufoodEndpoints.LOGIN_PAGE)
            val stillLoginForm = back.userField != null && back.passwordField != null
            val messages = LoginPageParser.messages(html).map { logSnippet(it, secrets, 200) }
            Log.w(
                TAG,
                "Form login did not reach the main page: HTTP $code, ended at $landedOn, " +
                    "login form shown again: $stillLoginForm, page messages: $messages, " +
                    "sent: ${page.describe()}"
            )
            when {
                // The site answered with its login page and told us why: show that.
                stillLoginForm && messages.size == 1 -> LoginResult.Failure(messages.single())
                stillLoginForm -> LoginResult.Failure("$GENERIC_FAILURE_MESSAGE $SEE_LOG")
                else -> LoginResult.Failure(UNEXPECTED_REPLY_MESSAGE)
            }
        }
    }

    /**
     * Asks for the student's main page and says whether the site treats us as logged out.
     * Network errors and server errors throw or return false: they prove nothing.
     */
    suspend fun isSessionGone(): Boolean = http.io {
        val request = Request.Builder()
            .url(StufoodEndpoints.MAIN_STUDENT)
            .header("Accept", StufoodHttp.HTML_ACCEPT)
            .tag(SessionProbe::class.java, SessionProbe)
            .build()
        http.client.newCall(request).execute().use { response ->
            when {
                response.code == 401 -> true
                StufoodEndpoints.isLoginPath(response.request.url.encodedPath) -> true
                !response.isSuccessful -> false
                else -> {
                    val doc = Jsoup.parse(response.body?.string().orEmpty())
                    doc.getElementById("body_lblFullname") == null &&
                        doc.selectFirst("input[type=password]") != null
                }
            }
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

    /** First part of a server reply for the log: one line, with anything the user typed blanked. */
    private fun logSnippet(text: String, secrets: List<String>, max: Int = 160): String =
        secrets.filter { it.length >= 2 }
            .fold(text) { acc, secret -> acc.replace(secret, "***") }
            .replace(Regex("\\s+"), " ")
            .take(max)

    private companion object {
        const val TAG = "AuthApi"
        val MAIN_STUDENT_PATH: String = URI(StufoodEndpoints.MAIN_STUDENT).path
        /** Same wording parseLoginResponse falls back to. */
        const val GENERIC_FAILURE_MESSAGE = "Login failed. Please check your credentials and try again."
        const val SEE_LOG = "Details are in the app log (Settings > Releases & Issues)."
        const val UNEXPECTED_REPLY_MESSAGE =
            "The login service gave an unexpected reply. The site may have changed. $SEE_LOG"
    }

    /**
     * The endpoint replies with an ASP.NET-style AJAX envelope, e.g.
     * `{"d":{"Key":false,"Value":"ERROR MESSAGE HERE"}}`. We only ever want to show
     * the person the human-readable `Value`, never the surrounding JSON.
     *
     * Returns null when the reply is not that envelope (no `d` object, or no `Key`): a
     * renamed method or a server error would otherwise look like a wrong password. What
     * the server said goes to the log (with the typed credentials blanked out).
     */
    private fun parseLoginResponse(code: Int, responseText: String, secrets: List<String>): LoginResult? {
        val d = try {
            JSONObject(responseText).optJSONObject("d")
        } catch (_: Exception) {
            null
        }
        if (d == null || !d.has("Key")) {
            Log.w(TAG, "Unexpected AJAX login reply: HTTP $code, ${responseText.length} chars, starts: ${logSnippet(responseText, secrets)}")
            return null
        }

        if (d.optBoolean("Key", false)) return LoginResult.Success

        // optString on a JSON null returns the text "null" on Android.
        val value = if (d.isNull("Value")) null else d.optString("Value").trim()
        val message = if (!value.isNullOrEmpty()) value else "Login failed. Please check your credentials and try again."
        return LoginResult.Failure(message)
    }
}
