package ir.mums.stufood.data.legacy

    // Field names taken directly from a captured browser session (HAR).
internal object LegacyFields {
    const val MEAL = "ctl00\$body\$dpFoodMeal"
    const val NEXT_WEEK_BTN = "ctl00\$body\$btnNextWeek"
    const val LAST_WEEK_BTN = "ctl00\$body\$btnlastWeek"
    const val TODAY_BTN = "ctl00\$body\$btnToday"
    const val FILE_UPLOAD = "ctl00\$body\$fuAttachment"
    const val CREDIT_ELEMENT_ID = "body_lblStuCredit"
    const val PLACEHOLDER_VALUE = "0"

    // ---- Food exchange ("تبادل غذا") modal ----
    const val EXCHANGE_TYPE = "ctl00\$body\$rbList"
    const val EXCHANGE_SELF = "ctl00\$body\$dpSelectSelf"
    const val EXCHANGE_FOOD = "ctl00\$body\$dpFoodForExchange"
    const val EXCHANGE_STUDENT_NUM = "ctl00\$body\$txtSearchStuNum"
    const val EXCHANGE_STUDENT_SEARCH_BTN = "ctl00\$body\$btnSearchStuFood"
    const val EXCHANGE_CONFIRM_BTN = "ctl00\$body\$btnExchangeFood"

    // ---- Hidden fields that the site's JS populates before a postback ----
    const val SELECTED_FOOD_ID = "ctl00\$body\$hdnSelectFood"
    const val SELECTED_SELF_FOR_EXCHANGE = "ctl00\$body\$hdnSelectedSelfForExchange"
    const val SELECTED_FOOD_FOR_EXCHANGE = "ctl00\$body\$hdnSelectedFoodForExchange"
    // Mirrors rbList — the site's JS sets this for types 3/4 before submitting
    const val HF_SELECTED_VALUE = "ctl00\$body\$hfSelectedValue"
}
