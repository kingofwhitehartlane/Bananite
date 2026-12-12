package ir.mums.stufood.data.auth

/**
 * @property problem why [captchaImage] is null, in words fit for the screen. The details
 *   (what the page contained, HTTP codes) are in the log, not here.
 */
data class LoginPageData(val captchaImage: ByteArray?, val problem: String? = null)

sealed class LoginResult {
    object Success : LoginResult()
    data class Failure(val message: String) : LoginResult()
}
