package ir.mums.stufood.data.net

import android.content.Context
import ir.mums.stufood.data.InMemoryCookieJar
import ir.mums.stufood.data.SessionExpiredException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Request tag of the session check itself, so that it doesn't report suspicions about itself. */
object SessionProbe

/** A non-2xx answer from the site. [code] is the HTTP status. */
class StufoodHttpException(val code: Int, message: String) : IOException(message)

/**
 * The one OkHttp client shared by every API class (auth, old reservation, new
 * reservation, buy-food). Cookies live in the [InMemoryCookieJar], so every API
 * class automatically shares the same ASP.NET session.
 *
 * Two flavours of call live here:
 *  - the original *blocking* helpers ([io], [get], [client]) that the old WebForms
 *    code uses from inside `withContext(Dispatchers.IO)`; and
 *  - cancellable `suspend` helpers ([getText], [postPageMethod]) used by the new JSON
 *    menu, so that cancelling a coroutine (e.g. leaving a week while it is still
 *    loading) really cancels the in-flight HTTP call instead of letting it finish.
 */
class StufoodHttp(
    cookieJar: InMemoryCookieJar,
    context: Context,
    /** Called when a reply looks like the site no longer knows us. */
    private val onSessionSuspect: () -> Unit
) {

    private val appContext = context.applicationContext

    /** Built once, on the first request (OkHttp worker thread — never main). */
    private val chromeHeaders: List<Pair<String, String>> by lazy { ChromeHeaders.build(appContext) }

    val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .addInterceptor { chain ->
            val builder = chain.request().newBuilder()
            chromeHeaders.forEach { (name, value) -> builder.header(name, value) }
            val original = chain.request()
            val response = chain.proceed(builder.build())
            // A request for some other page that answers 401, or ends up on the login page.
            if (original.tag(SessionProbe::class.java) == null &&
                !StufoodEndpoints.isLoginPath(original.url.encodedPath) &&
                (response.code == 401 || StufoodEndpoints.isLoginPath(response.request.url.encodedPath))
            ) {
                onSessionSuspect()
            }
            response
        }
        .build()

    // ------------------------------------------------------------------
    // Blocking helpers (old WebForms code)
    // ------------------------------------------------------------------

    /** Runs [block] on the IO dispatcher. The blocking helpers must only be used inside it. */
    suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    fun get(url: String, referer: String? = null, accept: String = HTML_ACCEPT): Response {
        val req = Request.Builder()
            .url(url)
            .header("Accept", accept)
            .apply { if (referer != null) header("Referer", referer) }
            .get()
            .build()
        return client.newCall(req).execute()
    }

    // ------------------------------------------------------------------
    // Cancellable helpers (new JSON menu)
    // ------------------------------------------------------------------

    /** GET [url] and return the body as text. Cancelling the coroutine cancels the call. */
    suspend fun getText(url: String, referer: String? = null): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept", HTML_ACCEPT)
            .apply { if (referer != null) header("Referer", referer) }
            .get()
            .build()
        return client.newCall(request).await().readText()
    }

    /**
     * Calls an ASP.NET PageMethod (`POST <pageUrl>/<method>` with a JSON body) the way the
     * site's own jQuery does, and returns the `d` payload of the reply: a `JSONObject`,
     * `JSONArray`, `String`, or `null`.
     *
     * @throws SessionExpiredException if the reply is not JSON (the session ended and
     *         ASP.NET redirected us to the HTML login page).
     * @throws StufoodHttpException for any other non-2xx status.
     */
    suspend fun postPageMethod(
        pageUrl: String,
        method: String,
        payload: JSONObject = JSONObject()
    ): Any? {
        val request = Request.Builder()
            .url("$pageUrl/$method")
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Origin", StufoodEndpoints.BASE)
            .header("Referer", pageUrl)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val response = client.newCall(request).await()
        val code = response.code
        val successful = response.isSuccessful
        val text = response.readText()

        if (!successful) {
            // ASP.NET reports PageMethod exceptions as 500 + {"Message": "..."}. Keep the
            // server's message out of the UI (callers show friendly text) but in the log.
            throw StufoodHttpException(code, "HTTP $code from $method: ${text.take(200)}")
        }
        return PageMethodReply.unwrap(text)
    }

    // ------------------------------------------------------------------

    private suspend fun Response.readText(): String =
        // Reading the body is blocking network I/O, never do it on the caller's (main) thread.
        withContext(Dispatchers.IO) { use { it.body?.string().orEmpty() } }

    companion object {
        const val HTML_ACCEPT =
            "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp," +
                "image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7"
        const val IMAGE_ACCEPT = "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8"

        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

/** Suspends until the call finishes; cancelling the coroutine cancels the call. */
private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (cont.isActive) cont.resume(response) else response.close()
        }
    })
}
