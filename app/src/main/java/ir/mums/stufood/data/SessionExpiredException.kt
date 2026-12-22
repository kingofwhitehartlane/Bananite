package ir.mums.stufood.data

/**
 * Thrown when a page that needs a logged-in session comes back as something else
 * (usually the login page). Callers turn this into a "please log in again" message.
 */
class SessionExpiredException(
    message: String = "Expected page not found (session expired?)"
) : IllegalStateException(message) {
    init {
        // A hint only: the repository checks with the site before logging anyone out, because
        // some pages also throw this for other reasons ("Buy Food isn't available right now").
        SessionSignals.suspect()
    }
}

/** Lets any layer say "the session may be gone" without knowing about the repository. */
object SessionSignals {
    @Volatile
    var listener: (() -> Unit)? = null

    fun suspect() { listener?.invoke() }
}
