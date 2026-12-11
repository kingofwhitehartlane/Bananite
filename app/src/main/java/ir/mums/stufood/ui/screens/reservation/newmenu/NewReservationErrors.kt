package ir.mums.stufood.ui.screens.reservation.newmenu

import android.util.Log
import ir.mums.stufood.data.SessionExpiredException

internal const val GENERIC_ERROR = "Something went wrong. Please try again in a moment."
internal const val SESSION_EXPIRED_ERROR = "Your session has expired. Please log in again."

/**
 * Turns an exception into text that is safe to show: never raw exception or server
 * text. Logs the real cause.
 */
internal fun Throwable.toUserMessage(tag: String): String {
    Log.e(tag, "Request failed", this)
    return if (this is SessionExpiredException) SESSION_EXPIRED_ERROR else GENERIC_ERROR
}
