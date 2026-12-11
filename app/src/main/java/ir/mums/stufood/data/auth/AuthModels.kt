package ir.mums.stufood.data.auth

data class LoginPageData(val captchaImage: ByteArray?)

sealed class LoginResult {
    object Success : LoginResult()
    data class Failure(val message: String) : LoginResult()
}
