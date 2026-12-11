package ir.mums.stufood.data.legacy

import ir.mums.stufood.data.SessionExpiredException
import ir.mums.stufood.data.html.snapshotForm
import ir.mums.stufood.data.net.StufoodEndpoints
import ir.mums.stufood.util.Money
import ir.mums.stufood.util.normalizePersianDigits
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** Turns the old WebForms reservation page's HTML into [ReservationPage]. Pure: no network. */
internal object LegacyReservationParser {

    // Badge labels for the header <div>'s CSS class, per the legend on the site:
    //   NotRecivedFood, RecivedFood, DaySeal, ChangeFood, OnlineDaySaleReserve,
    //   NoReserve, NoFoodChange, OnlineDaySaleWaitingReserve
    private val statusBadgeLabels = mapOf(
        "NotRecivedFood" to "دریافت نکرده",
        "RecivedFood" to "دریافت کرده",
        "DaySeal" to "روز فروش",
        "ChangeFood" to "امکان تغییر غذا",
        "OnlineDaySaleReserve" to "روزفروش آنلاین",
        "NoReserve" to "مهلت رزرو گذشته است",
        "NoFoodChange" to "عدم امکان تغییر غذا",
        "OnlineDaySaleWaitingReserve" to "در لیست انتظار تایید روزفروش"
    )

    private val dayDateIdRegex = Regex("^body_rptFoodDiet_lblDayDate_(\\d+)$")

    fun parseReservationPage(html: String): ReservationPage {
        val doc = Jsoup.parse(html, StufoodEndpoints.LEGACY_RESERVATION)

        // ---- Meal dropdown ("انتخاب نمایید" placeholder included) ----
        val mealSelect = doc.selectFirst("select[name='${LegacyFields.MEAL}']")
            ?: throw SessionExpiredException()
        val mealOptions = mealSelect?.select("option")
            ?.map { it.text().trim() to (it.attr("value").ifEmpty { it.text() }) }
            ?: emptyList()
        val selectedMeal = mealSelect?.select("option[selected]")?.firstOrNull()?.attr("value")
            ?: mealOptions.firstOrNull { it.second == LegacyFields.PLACEHOLDER_VALUE }?.second
            ?: LegacyFields.PLACEHOLDER_VALUE

        // ---- Credit / balance ----
        val creditRaw = doc.getElementById(LegacyFields.CREDIT_ELEMENT_ID)?.text()?.trim()
        val creditToman = creditRaw?.let { Money.parseRialTextToTomanLabel(it) }

        // ---- Nav buttons ----
        val today = parseButtonState(doc, LegacyFields.TODAY_BTN)
        val nextWeek = parseButtonState(doc, LegacyFields.NEXT_WEEK_BTN)
        val lastWeek = parseButtonState(doc, LegacyFields.LAST_WEEK_BTN)

        // ---- Days: discovered generically via lblDayDate_<N>, which is always
        // present no matter the day's state. ----
        val dayIndices = doc.select("span[id]")
            .mapNotNull { el -> dayDateIdRegex.find(el.attr("id"))?.groupValues?.get(1)?.toIntOrNull() }
            .distinct()
            .sorted()

        val days = dayIndices.map { i -> parseDay(doc, i) }

        return ReservationPage(
            fieldSnapshot = snapshotForm(doc),
            mealOptions = mealOptions,
            selectedMeal = selectedMeal,
            creditToman = creditToman,
            today = today,
            nextWeek = nextWeek,
            lastWeek = lastWeek,
            days = days,
            exchangeDialog = parseExchangeDialog(doc)
        )
    }

    private fun parseDay(doc: Document, i: Int): DayInfo {
        val dateLabel = doc.getElementById("body_rptFoodDiet_lblDayDate_$i")?.text()?.trim().orEmpty()
        val rawMessage = doc.getElementById("body_rptFoodDiet_lblMsg_$i")?.text()?.trim().orEmpty()
        val message = rawMessage.trim('(', ')', ' ', '\u200c').trim().ifEmpty { null }

        val selfLabelEl = doc.getElementById("body_rptFoodDiet_lblSelf_$i")
        val selfLabelText = selfLabelEl?.text()?.trim()

        val cafeteriaSelect = doc.getElementById("body_rptFoodDiet_dpSelf_$i")
        val cafeteriaFieldName = cafeteriaSelect?.attr("name")?.takeIf { it.isNotBlank() }
        val cafeteriaOptions = cafeteriaSelect?.select("option")
            ?.map { it.text().trim() to (it.attr("value").ifEmpty { it.text() }) }
            ?: emptyList()
        val selectedCafeteria = cafeteriaSelect?.select("option[selected]")?.firstOrNull()?.attr("value")
            ?: cafeteriaOptions.firstOrNull()?.second

        val noFoodEl = doc.getElementById("body_rptFoodDiet_dvNoFood_$i")
        val noFoodDefined = noFoodEl != null && noFoodEl.text().isNotBlank()

        val table = doc.getElementById("body_rptFoodDiet_grdDiet_$i")
        val dietOptions = table?.select("input[type=radio]")?.map { radio -> parseDietOption(table, radio) }
            ?: emptyList()

        val commentBtn = doc.getElementById("body_rptFoodDiet_btnComment_$i")
        val commentFieldName = commentBtn?.attr("name")?.takeIf { it.isNotBlank() }

        val headerDiv = doc.getElementById("body_rptFoodDiet_dvHeader_$i")
        val statusBadge = headerDiv?.classNames()?.firstNotNullOfOrNull { statusBadgeLabels[it] }

        val daySealText = doc.getElementById("body_rptFoodDiet_lblDaySeals_$i")
            ?.text()?.trim()?.ifEmpty { null }

        val hasSelf = !selfLabelText.isNullOrBlank()
        val hasSelect = cafeteriaFieldName != null
        val hasTable = dietOptions.isNotEmpty()
        val checkedOption = dietOptions.firstOrNull { it.checked }
        val hasExchangeAction = dietOptions.any {
            it.exchangeFieldName != null || it.cancelExchangeFieldName != null
        }

        val status = when {
            noFoodDefined -> DayStatus.NO_FOOD_DEFINED

            // Informational-only day (no cafeteria select, no diet table): either the
            // day is off-limits, or nothing was reserved for it at all.
            hasSelf && !hasSelect && !hasTable -> {
                if (containsAny("مجاز", message, selfLabelText)) {
                    DayStatus.NOT_ALLOWED
                } else {
                    DayStatus.NOT_RESERVED
                }
            }

            // Read-only history with a diet table (past reservation): received / not
            // received, told apart by the message text.
            hasSelf && hasTable -> {
                when {
                    containsAny("دریافت نشده", message) -> DayStatus.NOT_RECEIVED
                    containsAny("دریافت شده", message) -> DayStatus.RECEIVED

                    // If the site is still offering exchange, this is not a plain received day.
                    hasExchangeAction -> DayStatus.RESERVED

                    checkedOption?.disabled == true -> DayStatus.RECEIVED
                    else -> DayStatus.RESERVED
                }
            }

            // Cafeteria chosen but nothing chosen yet, still needs to pick a cafeteria.
            hasSelect && !hasTable -> DayStatus.SELECT_CAFETERIA

            // Cafeteria select is present alongside the diet table. A *disabled*
            // checked radio here does NOT mean "received" by itself — the deadline for
            // changing the diet may simply have passed while the reservation (and
            // possibly the cafeteria choice, or an exchange offer) is still active;
            // the real "received" / "not received" distinction only ever shows up via
            // the day's message text, exactly like the branch above. Treating disabled
            // as RECEIVED here used to hide the cafeteria dropdown and the exchange
            // controls on days like "( فقط امکان تغییر سلف می باشد )" — fixed.
            hasSelect && hasTable -> {
                when {
                    checkedOption == null -> DayStatus.SELECT_DIET
                    containsAny("دریافت نشده", message) -> DayStatus.NOT_RECEIVED
                    containsAny("دریافت شده", message) -> DayStatus.RECEIVED
                    else -> DayStatus.RESERVED
                }
            }

            else -> DayStatus.UNKNOWN
        }

        return DayInfo(
            index = i,
            dateLabel = dateLabel,
            message = message,
            statusBadge = statusBadge,
            status = status,
            selfLabel = selfLabelText,
            cafeteriaFieldName = cafeteriaFieldName,
            cafeteriaOptions = cafeteriaOptions,
            selectedCafeteria = selectedCafeteria,
            dietOptions = dietOptions,
            commentFieldName = commentFieldName,
            daySealText = daySealText
        )
    }

    private fun containsAny(needle: String, vararg texts: String?): Boolean =
        texts.any { it != null && it.contains(needle) }

    private fun parseDietOption(table: Element, radio: Element): DietOption {
        val name = radio.attr("name")
        val checked = radio.hasAttr("checked")
        val disabled = radio.hasAttr("disabled")
        val radioId = radio.attr("id")
        val labelEl = table.selectFirst("label[for='$radioId']")
        val rawText = labelEl?.text().orEmpty()
        val (foodName, priceRial) = parseDietLabelText(rawText)

        val row = radio.parents().firstOrNull { it.tagName() == "tr" }

        // Buttons are matched with `name$=…` (ends with) rather than `~=` because the
        // name attribute is one long ASP.NET id, not space-separated words.

        // The cancel button (an <input type="image"> whose name ends in btnCancel)
        // lives in the same row as the checked radio, when cancellation is allowed.
        val cancelBtn = row?.selectFirst("input[type=image][name\$=btnCancel]")
        val cancelFieldName = if (checked) cancelBtn?.attr("name")?.takeIf { it.isNotBlank() } else null

        // "درخواست تبادل با دانشجویان" — offered when the diet is locked (or otherwise
        // not directly cancellable) but the site still allows putting it up for
        // exchange. Lives in the same row as the checked radio.
        val exchangeBtn = row?.selectFirst("input[type=image][name\$=btnSellFood]")
        val exchangeFieldName = exchangeBtn?.attr("name")?.takeIf { it.isNotBlank() }
        val exchangeFoodId = exchangeBtn?.attr("attre")?.takeIf { it.isNotBlank() }

        // Once an exchange request has been placed, the site swaps btnSellFood for
        // btnCancelSellFood in the same spot — "انصراف از تبادل غذا".
        val cancelExchangeBtn = row?.selectFirst("input[type=image][name\$=btnCancelSellFood]")
        val cancelExchangeFieldName = cancelExchangeBtn?.attr("name")?.takeIf { it.isNotBlank() }

        return DietOption(
            fieldName = name,
            label = foodName,
            priceRial = priceRial,
            priceToman = priceRial?.let { Money.formatRialAsToman(it) },
            checked = checked,
            disabled = disabled,
            cancelFieldName = cancelFieldName,
            exchangeFieldName = exchangeFieldName,
            cancelExchangeFieldName = cancelExchangeFieldName,
            exchangeFoodId = exchangeFoodId
        )
    }

    /**
     * Splits a diet radio's label text (e.g. "چلو کباب کوبیده -  (کالری : 1050) ( قیمت : 160000 ریال)")
     * into the food name (calories dropped entirely, per requirements) and the Rial
     * price. Both "قیمت" and "قیمت" spelling variants seen on the site are handled,
     * as is the optional trailing "ریال" unit and the presence/absence of a "-" separator.
     */
    private fun parseDietLabelText(rawText: String): Pair<String, Long?> {
        val priceMatch = dietPriceRegex.find(rawText)
        val price = priceMatch?.groupValues?.get(2)
            ?.replace(",", "")
            ?.replace("\u066c", "")
            ?.let { normalizePersianDigits(it) }
            ?.toLongOrNull()

        // Name = everything before the first "(" (calorie/price parenthetical),
        // with a trailing dash/space trimmed off.
        val name = rawText.substringBefore("(").trim().trimEnd('-', ' ').trim()

        return name to price
    }

    /** Matches the price in a diet label; "قیمت" is spelled with either the Persian (ی) or Arabic (ي) yeh. */
    private val dietPriceRegex =
        Regex("(\u0642\u06cc\u0645\u062a|\u0642\u064a\u0645\u062a)\\s*[:\uff1a]?\\s*([0-9\u06f0-\u06f9,\u066c]+)")

    /**
     * A nav button (Today / Next week / Previous week) can be: absent entirely,
     * present but disabled, or present and clickable. We treat only the last case as
     * usable.
     */
    private fun parseButtonState(doc: Document, fieldName: String): ButtonState {
        val btn = doc.selectFirst("input[name='$fieldName']") ?: return ButtonState(exists = false, isUsable = false)
        val disabled = btn.hasAttr("disabled")
        return ButtonState(exists = true, isUsable = !disabled)
    }

    /**
     * Parses the "تبادل غذا" (food exchange) modal, if it's present in this response.
     * The modal's controls (`rbList`, `dpSelectSelf`, `dpFoodForExchange`,
     * `txtSearchStuNum`, `dvChangeFood`, `dvChangeFoodWidthStudent`,
     * `lblDestStudent`) are page-level, singleton controls — there's exactly one
     * modal, regardless of which day/option opened it, so we just look for `rbList`
     * to decide whether the dialog is currently showing.
     */
    private fun parseExchangeDialog(doc: Document): ExchangeDialogData? {
        val radios = doc.select("input[name='${LegacyFields.EXCHANGE_TYPE}']")
        if (radios.isEmpty()) return null

        val types = radios.map { radio ->
            val id = radio.attr("id")
            val label = doc.selectFirst("label[for='$id']")?.text()?.trim().orEmpty()
            label to radio.attr("value")
        }
        val selectedType = radios.firstOrNull { it.hasAttr("checked") }?.attr("value")
            ?: types.firstOrNull()?.second.orEmpty()

        val selfSelect = doc.getElementById("dpSelectSelf")
        val selfOptions = selfSelect?.select("option")?.map { it.text().trim() to it.attr("value") } ?: emptyList()
        val selectedSelf = selfSelect?.select("option[selected]")?.firstOrNull()?.attr("value")
            ?: selfOptions.firstOrNull()?.second

        val foodSelect = doc.getElementById("dpFoodForExchange")
        val foodOptions = foodSelect?.select("option")?.map { it.text().trim() to it.attr("value") } ?: emptyList()
        val selectedFood = foodSelect?.select("option[selected]")?.firstOrNull()?.attr("value")
            ?: foodOptions.firstOrNull()?.second

        val changeFoodDiv = doc.getElementById("dvChangeFood")
        val showChangeFoodFields = changeFoodDiv != null && !isHidden(changeFoodDiv)

        val studentDiv = doc.getElementById("dvChangeFoodWidthStudent")
        val showStudentSearchFields = studentDiv != null && !isHidden(studentDiv)

        val destLabel = doc.getElementById("body_lblDestStudent")?.text()?.trim()?.ifEmpty { null }
        val studentNumber = doc.getElementById("body_txtSearchStuNum")?.attr("value")?.ifEmpty { null }

        return ExchangeDialogData(
            exchangeTypes = types,
            selectedExchangeType = selectedType,
            selfOptions = selfOptions,
            selectedSelf = selectedSelf,
            foodOptions = foodOptions,
            selectedFood = selectedFood,
            showChangeFoodFields = showChangeFoodFields,
            showStudentSearchFields = showStudentSearchFields,
            studentNumber = studentNumber,
            destStudentLabel = destLabel
        )
    }

    private fun isHidden(el: Element): Boolean {
        val style = el.attr("style").replace(" ", "").lowercase()
        return style.contains("display:none")
    }
}
