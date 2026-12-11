package ir.mums.stufood.data.session

import ir.mums.stufood.data.InMemoryCookieJar
import ir.mums.stufood.data.net.StufoodEndpoints
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Who is logged in right now.
 *
 * "Logged in" is tracked explicitly rather than inferred from cookies: ASP.NET hands out
 * an anonymous `ASP.NET_SessionId` as soon as the login page is fetched, so "has a
 * session cookie" is also true for a user who has never logged in.
 */
class StufoodSession(private val cookieJar: InMemoryCookieJar) {

    /** True only between a successful login and [clear]. */
    @Volatile
    private var authenticated = false

    private val _studentName = MutableStateFlow<String?>(null)
    /** Cached full name shown on the student's main page. Null if not logged in / not found. */
    val studentName: StateFlow<String?> = _studentName

    private val _sessionEpoch = MutableStateFlow(0)
    /** Bumps on every [clear]; ViewModels drop their cached data when it changes. */
    val sessionEpoch: StateFlow<Int> = _sessionEpoch

    fun markAuthenticated() {
        authenticated = true
    }

    fun cacheStudentName(name: String) {
        _studentName.value = name
    }

    fun isLoggedIn(): Boolean = authenticated && cookieJar.hasSessionFor(StufoodEndpoints.HOST)

    fun clear() {
        authenticated = false
        cookieJar.clear()
        _studentName.value = null
        _sessionEpoch.update { it + 1 }
    }
}
