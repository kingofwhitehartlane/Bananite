package ir.mums.stufood.data

/**
 * Thrown when a page that needs a logged-in session comes back as something else
 * (usually the login page). Callers turn this into a "please log in again" message.
 */
class SessionExpiredException(
    message: String = "Expected page not found (session expired?)"
) : IllegalStateException(message)
