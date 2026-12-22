package ir.mums.stufood.data.net

/** Every URL the app talks to, in one place. */
internal object StufoodEndpoints {
    const val HOST = "stufood.mums.ac.ir"
    const val BASE = "https://$HOST"

    const val LOGIN_PAGE = "$BASE/Default.aspx"
    const val LOGIN_AJAX = "$BASE/Default.aspx/login"
    const val MAIN_STUDENT = "$BASE/WebForm/Student/Form_MainStudent.aspx"

    /** The old WebForms reservation page (full-form postbacks). Still reachable on the site. */
    const val LEGACY_RESERVATION = "$BASE/WebForm/StudentReserveFood.aspx"

    /**
     * The redesigned reservation page. The page itself is a static shell; everything
     * interactive goes through JSON "PageMethod" endpoints at `<this url>/<MethodName>`.
     */
    const val NEW_RESERVATION = "$BASE/WebForm/NewReserveFood.aspx"

    const val BUY_FOOD = "$BASE/WebForm/Student/BuyFood.aspx"

    /** True if [path] is the login page (or its AJAX method). */
    fun isLoginPath(path: String): Boolean =
        path == "/" || path.startsWith("/Default.aspx", ignoreCase = true)
}
