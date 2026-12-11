package ir.mums.stufood.data.net

import ir.mums.stufood.data.SessionExpiredException
import org.json.JSONException
import org.json.JSONObject

/** Unwraps ASP.NET PageMethod replies. Pure function: unit-testable on the JVM. */
internal object PageMethodReply {

    /**
     * `{"d": ...}` text -> the `d` value (`JSONObject`, `JSONArray`, `String`) or null.
     *
     * @throws SessionExpiredException if the text is not JSON: the session ended and
     *         ASP.NET redirected the call to the HTML login page.
     */
    fun unwrap(text: String): Any? {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{")) throw SessionExpiredException()
        val root = try {
            JSONObject(trimmed)
        } catch (e: JSONException) {
            throw SessionExpiredException()
        }
        if (!root.has("d") || root.isNull("d")) return null
        return root.get("d")
    }
}
