package ir.mums.stufood.ui.screens.reservation.newmenu

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ir.mums.stufood.BananiteApp
import ir.mums.stufood.data.StufoodRepository
import ir.mums.stufood.data.history.HistoryDaySnapshot
import ir.mums.stufood.data.history.HistorySnapshot
import ir.mums.stufood.data.history.isNotReservedLabel
import ir.mums.stufood.data.reservation.NewActionResult
import ir.mums.stufood.data.reservation.NewDay
import ir.mums.stufood.data.reservation.NewFood
import ir.mums.stufood.data.reservation.NewMeal
import ir.mums.stufood.data.reservation.NewWeekSummaryItem
import ir.mums.stufood.data.reservation.WeekMath
import ir.mums.stufood.util.JalaliCalendar
import ir.mums.stufood.util.normalizePersianDigits
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.LocalDate

private const val TAG = "NewReservationVM"

/** Max simultaneous per-day food requests (a browser keeps about as many connections open). */
private const val MAX_PARALLEL_DAY_LOADS = 4

private const val COMMENT_MAX_LENGTH = 250   // the site's textarea has data-maxlength=250

/**
 * State and actions of the new reservation menu.
 *
 * How the site works, and so how this class works: one call fetches the week's days;
 * then, for each day that has a cafeteria chosen, two more calls fetch that day's
 * sub-cafeterias and foods. We do the same, but show each day as soon as it arrives.
 * After any state-changing action the week is reloaded; days that did not change keep
 * the foods they already have (so only the acted-on day is fetched again).
 */
class NewReservationViewModel(
    private val repo: StufoodRepository = BananiteApp.instance.repository
) : ViewModel() {

    private val api = repo.reservation
    private val history = BananiteApp.instance.foodHistory

    // ------------------------------------------------------------------ exposed state

    private val _state = MutableStateFlow(NewReservationUiState())
    val state: StateFlow<NewReservationUiState> = _state

    /** True while a pull-to-refresh is running (the page stays visible meanwhile). */
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing

    /** One-shot texts for the snackbar. A channel, so two identical messages both show. */
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private val _confirmation = MutableStateFlow<PendingConfirmation?>(null)
    val confirmation: StateFlow<PendingConfirmation?> = _confirmation

    private val _comment = MutableStateFlow<CommentDraftState?>(null)
    val comment: StateFlow<CommentDraftState?> = _comment

    private val exchange = NewExchangeController(
        api = api,
        scope = viewModelScope,
        freshFood = ::freshFood,
        isDayReady = ::isDayReady,
        onCompleted = { dayIndex, message ->
            message?.let(::post)
            reloadAfterAction(dayIndex)
        }
    )
    val exchangeDialog: StateFlow<ExchangeDialogState?> = exchange.state

    // Same animation preferences, with the same "disable all animations" override, as the old menu.
    private val bounciness: StateFlow<String> = BananiteApp.instance.userPrefs.bounciness
        .stateIn(viewModelScope, SharingStarted.Lazily, "medium")
    private val creditTransitionType: StateFlow<String> = BananiteApp.instance.userPrefs.creditTransitionType
        .stateIn(viewModelScope, SharingStarted.Lazily, "fade")
    private val disableAllAnimations: StateFlow<Boolean> = BananiteApp.instance.userPrefs.disableAllAnimations
        .stateIn(viewModelScope, SharingStarted.Lazily, false)

    val effectiveBounciness: StateFlow<String> =
        combine(bounciness, disableAllAnimations) { b, d -> if (d) "none" else b }
            .stateIn(viewModelScope, SharingStarted.Lazily, "medium")

    val effectiveCreditTransitionType: StateFlow<String> =
        combine(creditTransitionType, disableAllAnimations) { c, d -> if (d) "fade" else c }
            .stateIn(viewModelScope, SharingStarted.Lazily, "fade")

    /** Small status line shown while the whole page is busy (loading, switching week ...). */
    private val _statusText = MutableStateFlow<String?>(null)
    val statusText: StateFlow<String?> = _statusText

    val hapticFeedbackEnabled: StateFlow<Boolean> = BananiteApp.instance.userPrefs.hapticFeedbackEnabled
        .stateIn(viewModelScope, SharingStarted.Lazily, true)

    // ------------------------------------------------------------------ internals

    private var loadJob: Job? = null
    private var weekJob: Job? = null
    private var summaryJob: Job? = null
    private val dayJobs = HashMap<Int, Job>()           // touched on the main thread only
    private val dayLoadGate = Semaphore(MAX_PARALLEL_DAY_LOADS)

    /** The site's meal dropdown resets on every fresh page load; we remember the user's pick. */
    private var rememberedMeal = 0

    init {
        viewModelScope.launch {
            repo.sessionEpoch.drop(1).collect {
                cancelAll()
                rememberedMeal = 0
                _state.value = NewReservationUiState()
            }
        }
    }

    // ------------------------------------------------------------------ page load

    /** First load, and pull-to-refresh. */
    fun load() {
        loadJob?.cancel()
        val hadData = _state.value.phase == PagePhase.READY
        if (hadData) _refreshing.value = true else _state.update { it.copy(phase = PagePhase.LOADING) }
        _statusText.value = "در حال بارگذاری صفحه…"
        loadJob = viewModelScope.launch {
            try {
                val shell = api.fetchShell()
                history.recordCredit(shell.studentLabel, shell.creditToman)
                val mealId = pickMeal(shell.meals, _state.value.mealId)
                rememberedMeal = mealId
                _state.update {
                    it.copy(
                        phase = PagePhase.READY,
                        student = shell.studentLabel,
                        credit = shell.creditToman,
                        meals = shell.meals,
                        mealId = mealId,
                        exchangeTypes = shell.exchangeTypes,
                        commentSubjects = shell.commentSubjects
                    )
                }
                loadWeek(force = null, keepDays = hadData, status = "در حال بارگذاری صفحه…")
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                post(t.toUserMessage(TAG))
                _refreshing.value = false
                _statusText.value = null
                if (!hadData) _state.update { it.copy(phase = PagePhase.FAILED) }
            }
        }
    }

    private fun pickMeal(meals: List<NewMeal>, current: Int): Int =
        meals.firstOrNull { it.id == current }?.id
            ?: meals.firstOrNull { it.id == rememberedMeal }?.id
            ?: meals.firstOrNull { it.name.contains("ناهار") }?.id   // lunch is what people reserve most
            ?: meals.firstOrNull()?.id
            ?: 0

    // ------------------------------------------------------------------ meal & week

    fun selectMeal(mealId: Int) {
        val s = _state.value
        if (mealId == s.mealId) return
        logAction("ChangeMeal", s.mealId.toString(), mealId.toString(), "تغییر وعده غذایی")
        rememberedMeal = mealId
        _state.update { it.copy(mealId = mealId) }
        loadWeek(force = null, keepDays = true, status = "در حال تعویض وعده…")
    }

    fun previousWeek() = moveToWeek(_state.value.weekStart.minusDays(7), "PreviousWeek", "انتقال به هفته قبل", "رفتن به هفته قبل…")
    fun nextWeek() = moveToWeek(_state.value.weekStart.plusDays(7), "NextWeek", "انتقال به هفته بعد", "رفتن به هفته بعد…")

    fun currentWeek() {
        logAction("CurrentWeek", "", "", "انتقال به هفته جاری")
        _state.update { it.copy(weekStart = WeekMath.currentWeekStart()) }
        loadWeek(force = null, keepDays = true, status = "رفتن به امروز…")
    }

    private fun moveToWeek(target: LocalDate, actionType: String, details: String, status: String) {
        val from = _state.value.weekStart
        logAction(actionType, WeekMath.toServer(from), WeekMath.toServer(target), details)
        _state.update { it.copy(weekStart = target) }
        loadWeek(force = null, keepDays = true, status = status)
    }

    /**
     * Fetches the week and then each day's foods.
     *
     * @param force day indices whose foods must be fetched again; null = all days.
     * @param keepDays keep showing the current days while loading (used after an action,
     *        so the screen does not flash empty).
     */
    private fun loadWeek(force: Set<Int>?, keepDays: Boolean, status: String? = null) {
        weekJob?.cancel()
        summaryJob?.cancel()
        cancelDayJobs()
        val s = _state.value
        if (s.mealId == 0) {
            _refreshing.value = false
            _statusText.value = null
            _state.update { it.copy(weekPhase = WeekPhase.IDLE, days = emptyList()) }
            return
        }
        val mealId = s.mealId
        val weekStart = s.weekStart
        _statusText.value = status
        _state.update {
            it.copy(
                weekPhase = WeekPhase.LOADING,
                days = if (keepDays) it.days else emptyList(),
                summary = SummaryState.Loading
            )
        }
        weekJob = viewModelScope.launch {
            try {
                val fetched = api.loadWeek(mealId, weekStart)
                val previous = _state.value.days.associateBy { it.day.date }
                val days = fetched.map { buildDayUi(it, weekStart, previous[it.date], force) }
                _state.update { it.copy(weekPhase = WeekPhase.LOADED, days = days) }
                _refreshing.value = false
                _statusText.value = null
                loadSummary()
                days.filter { it.foodsPhase == FoodsPhase.LOADING }.forEach { startDayLoad(it.index, fetchSubSelfs = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                post(t.toUserMessage(TAG))
                _refreshing.value = false
                _statusText.value = null
                _state.update { it.copy(weekPhase = WeekPhase.FAILED, summary = SummaryState.Failed) }
            }
        }
    }

    private fun buildDayUi(day: NewDay, weekStart: LocalDate, previous: NewDayUi?, force: Set<Int>?): NewDayUi {
        val isToday = WeekMath.dateOf(weekStart, day.dayIndex) == WeekMath.today()
        val forced = force == null || day.dayIndex in force
        // Unchanged day we already loaded: keep its foods (and their tokens) as they are.
        if (!forced && previous != null && previous.foodsPhase == FoodsPhase.LOADED &&
            previous.selfId == day.selfId &&
            previous.day.selfId == day.selfId &&
            previous.day.subSelfId == day.subSelfId &&
            previous.day.reservedFoodId == day.reservedFoodId
        ) {
            return previous.copy(day = day, isToday = isToday)
        }
        val base = NewDayUi(
            day = day,
            selfId = day.selfId,
            subSelfId = day.subSelfId,
            foodsPhase = FoodsPhase.NEEDS_SELF,
            isToday = isToday
        )
        return when {
            // Like the site: past days show what was reserved, from the week data itself.
            day.isPast -> base.copy(foods = pastFoods(day), foodsPhase = FoodsPhase.LOADED)
            // Day sale: the site shows its text instead of a food list.
            day.hasDaySale -> base.copy(foodsPhase = FoodsPhase.LOADED)
            day.selfId > 0 -> base.copy(foodsPhase = FoodsPhase.LOADING)
            else -> base
        }
    }

    private fun pastFoods(day: NewDay): List<NewFood> =
        listOfNotNull(day.foods.firstOrNull { it.id == day.reservedFoodId || it.selected })

    private fun loadSummary() {
        summaryJob?.cancel()
        summaryJob = viewModelScope.launch {
            try {
                val items = api.loadSummary()
                _state.update { it.copy(summary = SummaryState.Loaded(items)) }
                saveToHistory(items)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                t.toUserMessage(TAG)   // logged; the summary card shows its own failure text
                _state.update { it.copy(summary = SummaryState.Failed) }
                saveToHistory(null)    // the week data alone is still worth keeping
            }
        }
    }

    // ------------------------------------------------------------------ food history

    /**
     * Hands the week the screen is showing to the local food history: the summary table
     * (what is reserved on each day) plus the week data behind it (received state, cafeteria,
     * price). Building the snapshot is a few list operations; the database write itself is
     * queued on the store's own low-priority thread, so this never slows the menu down.
     * Whether anything is saved at all (only the tracked student's data) is the store's call.
     */
    private fun saveToHistory(summary: List<NewWeekSummaryItem>?) {
        val s = _state.value
        if (s.phase != PagePhase.READY || s.days.isEmpty()) return
        val mealName = s.meals.firstOrNull { it.id == s.mealId }?.name ?: return
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val summaryByDate = summary.orEmpty().associateBy { historyDateKey(it.date) }
                val days = s.days.mapNotNull { ui -> historyDay(ui, summaryByDate[historyDateKey(ui.day.date)]) }
                history.recordWeek(
                    HistorySnapshot(
                        studentLabel = s.student, credit = null,
                        mealId = s.mealId, mealName = mealName, days = days
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                logHistoryFailure(t)
            }
        }
    }

    /** Just the student's name. The credit is saved by recordCredit, only when freshly fetched. */
    private fun saveProfileToHistory() {
        val s = _state.value
        if (s.student == null && s.credit == null) return
        history.recordWeek(
            HistorySnapshot(studentLabel = s.student, credit = null, mealId = 0, mealName = "", days = emptyList())
        )
    }

    private fun historyDateKey(date: String): String =
        JalaliCalendar.parse(date)?.format() ?: normalizePersianDigits(date).trim()

    /** Null = leave this day out (it is reserved but its food could not be named). */
    private fun historyDay(ui: NewDayUi, summary: NewWeekSummaryItem?): HistoryDaySnapshot? {
        val day = ui.day
        // The site's "رزرو نشده" placeholder is not a food and not evidence of a reservation
        // (parseSummary already blanks it; this is the belt-and-suspenders filter).
        val summaryName = summary?.dietName?.trim()
            ?.takeIf { it.isNotEmpty() && !isNotReservedLabel(it) }
        val reserved = day.hasReservation || summaryName != null
        val food: NewFood? = if (!reserved) null else
            ui.foods.firstOrNull { it.selected }
                ?: day.foods.firstOrNull { it.id == day.reservedFoodId && it.selected }
                ?: day.foods.firstOrNull { it.isReservation }
                ?: day.foods.firstOrNull { day.reservedFoodId > 0 && it.id == day.reservedFoodId }
        // The food's own name has no calories / markup; the summary's text is the fallback.
        val name = if (!reserved) null
        else food?.name?.trim()?.takeIf { it.isNotEmpty() } ?: summaryName ?: return null
        return HistoryDaySnapshot(
            date = day.date,
            dayName = day.dayName.ifBlank { summary?.dayName.orEmpty() },
            isPast = day.isPast,
            foodName = name,
            foodId = food?.id ?: day.reservedFoodId,
            selfName = summary?.selfName
                ?: day.selfOptions.firstOrNull { it.id > 0 && it.id == day.selfId }?.name,
            priceRial = food?.priceRial,
            headerClass = day.header?.cssClass,
            received = food?.received == true,
            onSale = food?.cancelSell == true
        )
    }

    private fun logHistoryFailure(t: Throwable) {
        android.util.Log.w(TAG, "Couldn't build the food history snapshot", t)
    }

    // ------------------------------------------------------------------ per-day loading

    /**
     * Loads one day's sub-cafeterias (optional) and foods. A day that fails shows a
     * retry button instead of a snackbar, so an offline phone does not spawn seven.
     */
    private fun startDayLoad(index: Int, fetchSubSelfs: Boolean) {
        dayJobs.remove(index)?.cancel()
        val s = _state.value
        val ui = s.days.firstOrNull { it.index == index } ?: return
        val selfId = ui.selfId
        if (selfId <= 0) return
        val mealId = s.mealId
        dayJobs[index] = viewModelScope.launch {
            try {
                dayLoadGate.withPermit {
                    var subSelfId = ui.subSelfId
                    if (fetchSubSelfs) {
                        val sub = api.fetchSubSelfs(selfId)
                        val saved = if (selfId == ui.day.selfId) ui.day.subSelfId else 0
                        subSelfId = if (sub.hasSubSelf && sub.options.any { it.id == saved }) saved else 0
                        updateDay(index) {
                            it.copy(
                                subSelfOptions = if (sub.hasSubSelf) sub.options else emptyList(),
                                subSelfId = subSelfId
                            )
                        }
                    }
                    val foods = api.fetchFoods(mealId, ui.day.date, selfId, subSelfId)
                    updateDay(index) { it.copy(foods = foods, foodsPhase = FoodsPhase.LOADED) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                t.toUserMessage(TAG)
                updateDay(index) { it.copy(foodsPhase = FoodsPhase.FAILED) }
            }
        }
    }

    fun retryDay(index: Int) {
        updateDay(index) { it.copy(foodsPhase = FoodsPhase.LOADING) }
        startDayLoad(index, fetchSubSelfs = true)
    }

    fun changeSelf(index: Int, selfId: Int) {
        val ui = dayUi(index) ?: return
        if (ui.selfId == selfId || index in _state.value.busyDays) return
        logAction("ChangeSelf", ui.selfId.toString(), selfId.toString(), " روز: ${ui.day.date}")
        updateDay(index) {
            it.copy(
                selfId = selfId,
                subSelfId = 0,
                subSelfOptions = emptyList(),
                foods = emptyList(),
                foodsPhase = if (selfId > 0) FoodsPhase.LOADING else FoodsPhase.NEEDS_SELF
            )
        }
        if (selfId > 0) startDayLoad(index, fetchSubSelfs = true) else dayJobs.remove(index)?.cancel()
    }

    fun changeSubSelf(index: Int, subSelfId: Int) {
        val ui = dayUi(index) ?: return
        if (ui.subSelfId == subSelfId || index in _state.value.busyDays) return
        updateDay(index) { it.copy(subSelfId = subSelfId, foods = emptyList(), foodsPhase = FoodsPhase.LOADING) }
        startDayLoad(index, fetchSubSelfs = false)
    }

    // ------------------------------------------------------------------ actions

    fun reserve(index: Int, food: NewFood) {
        val ui = dayUi(index) ?: return
        if (food.selected) return   // tapping the food that is already reserved changes nothing
        when {
            !ui.day.canReserve -> post("امکان رزرو غذا وجود ندارد.")
            ui.selfId <= 0 -> post("اطلاعات رزرو کامل نیست.")
            else -> runDayAction(
                index,
                reloadOnFailure = true,    // the site reloads after a refused reservation too
                okText = "غذا با موفقیت رزرو شد.",
                failText = "رزرو غذا انجام نشد."
            ) { api.reserve(food, ui.day.date, ui.selfId, ui.subSelfId) }
        }
    }

    fun requestCancelReservation(index: Int, food: NewFood) {
        val ui = dayUi(index) ?: return
        when {
            food.bsid <= 0 -> post("شناسه رزرو معتبر نیست.")
            !ui.day.canCancel -> post("امکان لغو رزرو وجود ندارد.")
            else -> _confirmation.value = PendingConfirmation.CancelReservation(index, food)
        }
    }

    fun requestCancelExchange(index: Int, food: NewFood) {
        if (food.bsid <= 0 || food.hashId.isBlank()) {
            post("اطلاعات غذا یا تاریخ معتبر نیست.")
            return
        }
        _confirmation.value = PendingConfirmation.CancelExchange(index, food)
    }

    fun requestDeliver(index: Int) {
        val bsid = dayUi(index)?.reservedBsid ?: return
        if (bsid <= 0) post("اطلاعات رزرو غذا کامل نیست.") else _confirmation.value = PendingConfirmation.Deliver(index, bsid)
    }

    fun requestRejectDelivery(index: Int) {
        val bsid = dayUi(index)?.reservedBsid ?: return
        if (bsid <= 0) post("اطلاعات رزرو غذا کامل نیست.") else _confirmation.value = PendingConfirmation.RejectDelivery(index, bsid)
    }

    fun dismissConfirmation() {
        _confirmation.value = null
    }

    fun confirm() {
        val pending = _confirmation.value ?: return
        _confirmation.value = null
        val ui = dayUi(pending.dayIndex) ?: return
        val mealId = _state.value.mealId
        when (pending) {
            is PendingConfirmation.CancelReservation -> {
                if (!dayReadyOrWarn(pending.dayIndex)) return
                runDayAction(
                    pending.dayIndex, reloadOnFailure = false,
                    okText = "رزرو غذا لغو شد.", failText = "لغو رزرو ناموفق بود."
                ) { api.cancelReservation(freshFood(pending.dayIndex, pending.food)) }
            }
            is PendingConfirmation.CancelExchange -> {
                if (!dayReadyOrWarn(pending.dayIndex)) return
                runDayAction(
                    pending.dayIndex, reloadOnFailure = false,
                    okText = "درخواست فروش غذا لغو شد.", failText = "لغو درخواست فروش ناموفق بود."
                ) { api.cancelSellFood(freshFood(pending.dayIndex, pending.food), ui.day.date) }
            }
            is PendingConfirmation.Deliver -> runDayAction(
                pending.dayIndex, reloadOnFailure = false,
                okText = "تحویل غذا ثبت شد.", failText = "ثبت تحویل غذا ناموفق بود."
            ) { api.deliver(pending.bsid, ui.day.date, mealId) }
            is PendingConfirmation.RejectDelivery -> runDayAction(
                pending.dayIndex, reloadOnFailure = false,
                okText = "عدم تحویل غذا ثبت شد.", failText = "ثبت عدم تحویل غذا ناموفق بود."
            ) { api.rejectDelivery(pending.bsid, ui.day.date, mealId) }
        }
    }

    /**
     * Runs one state-changing request for one day: shows the day busy, reports the
     * server's own message, then reloads the week (see [reloadAfterAction]).
     */
    private fun runDayAction(
        index: Int,
        reloadOnFailure: Boolean,
        okText: String,
        failText: String,
        call: suspend () -> NewActionResult
    ) {
        if (_state.value.busyDays.isNotEmpty()) return   // one request at a time, like the old menu
        setBusy(index, true)
        viewModelScope.launch {
            var reload = false
            try {
                val result = call()
                post(result.message ?: if (result.success) okText else failText)
                reload = result.success || reloadOnFailure
                if (result.success) refreshCredit()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                post(t.toUserMessage(TAG))
                reload = reloadOnFailure
            } finally {
                setBusy(index, false)
            }
            if (reload) reloadAfterAction(index)
        }
    }

    private fun reloadAfterAction(index: Int) = loadWeek(force = setOf(index), keepDays = true)

    private fun refreshCredit() {
        viewModelScope.launch {
            try {
                val shell = api.fetchShell()
                _state.update { it.copy(credit = shell.creditToman ?: it.credit) }
                history.recordCredit(shell.studentLabel, shell.creditToman)
                saveProfileToHistory()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Cosmetic: the credit simply stays as it was until the next refresh.
            }
        }
    }

    // ------------------------------------------------------------------ exchange

    fun openExchange(index: Int, food: NewFood) {
        val ui = dayUi(index) ?: return
        if (food.bsid <= 0 || food.hashId.isBlank()) {
            post("اطلاعات غذا یا تاریخ روز کامل نیست.")
            return
        }
        val s = _state.value
        exchange.open(index, ui.day.date, food, s.mealId, s.exchangeTypes)
    }

    fun dismissExchange() = exchange.dismiss()
    fun selectExchangeType(type: Int) = exchange.selectType(type)
    fun selectExchangeSelf(selfId: Int) = exchange.selectSelf(selfId)
    fun selectExchangeFood(foodId: Int) = exchange.selectFood(foodId)
    fun updateExchangeStudentNumber(value: String) = exchange.updateStudentNumber(value)
    fun searchExchangeStudent() = exchange.searchStudent()
    fun confirmExchange() = exchange.confirm()

    // ------------------------------------------------------------------ comment

    /** The site offers a comment only on today's card, for a food that was already received. */
    fun commentBsid(ui: NewDayUi): Long =
        if (ui.isToday) ui.foods.firstOrNull { it.received && it.bsid > 0 }?.bsid ?: 0L else 0L

    fun openComment(index: Int) {
        val ui = dayUi(index) ?: return
        val bsid = commentBsid(ui)
        if (bsid <= 0) post("شناسه رزرو غذا پیدا نشد.") else _comment.value = CommentDraftState(index, bsid)
    }

    fun dismissComment() {
        if (_comment.value?.busy != true) _comment.value = null
    }

    fun updateComment(title: String? = null, subjectId: Int? = null, text: String? = null) {
        _comment.update { c ->
            c?.copy(
                title = title ?: c.title,
                subjectId = subjectId ?: c.subjectId,
                text = text?.take(COMMENT_MAX_LENGTH) ?: c.text,
                error = null
            )
        }
    }

    fun submitComment() {
        val c = _comment.value ?: return
        if (c.busy) return
        val problem = when {
            c.bsid <= 0 -> "شناسه رزرو غذا معتبر نیست."
            c.title.isBlank() -> "لطفاً عنوان را وارد کنید."
            c.subjectId <= 0 -> "لطفاً موضوع را انتخاب کنید."
            c.text.isBlank() -> "لطفاً شرح را وارد کنید."
            else -> null
        }
        if (problem != null) {
            _comment.update { it?.copy(error = problem) }
            return
        }
        _comment.update { it?.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val r = api.saveComment(c.bsid, c.title.trim(), c.subjectId, c.text.trim())
                if (r.success) {
                    post(r.message ?: "درخواست با موفقیت ثبت شد.")
                    _comment.value = null
                } else {
                    _comment.update { it?.copy(busy = false, error = r.message ?: "ثبت درخواست انجام نشد.") }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                val message = t.toUserMessage(TAG)
                _comment.update { it?.copy(busy = false, error = message) }
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    /** The newest copy of [old] (same reservation) from the loaded day; its token may have rotated. */
    private fun freshFood(index: Int, old: NewFood): NewFood =
        dayUi(index)?.foods?.firstOrNull { it.id == old.id && it.bsid == old.bsid } ?: old

    /**
     * True when the day's foods are on screen. While a week reload is running the day has no
     * foods, so [freshFood] could only hand back the copy the dialog was opened with, whose
     * token the reload has already replaced.
     */
    private fun isDayReady(index: Int): Boolean = dayUi(index)?.foodsPhase == FoodsPhase.LOADED

    private fun dayReadyOrWarn(index: Int): Boolean =
        isDayReady(index).also { ready -> if (!ready) post("غذاها در حال بارگذاری است؛ چند لحظه بعد دوباره تلاش کنید.") }

    private fun dayUi(index: Int): NewDayUi? = _state.value.days.firstOrNull { it.index == index }

    private fun updateDay(index: Int, transform: (NewDayUi) -> NewDayUi) {
        _state.update { s -> s.copy(days = s.days.map { if (it.index == index) transform(it) else it }) }
    }

    private fun setBusy(index: Int, busy: Boolean) {
        _state.update { it.copy(busyDays = if (busy) it.busyDays + index else it.busyDays - index) }
    }

    private fun post(message: String) {
        _messages.trySend(message)
    }

    private fun logAction(type: String, old: String, new: String, details: String) {
        viewModelScope.launch { api.logAction(type, old, new, details) }
    }

    private fun cancelDayJobs() {
        dayJobs.values.forEach { it.cancel() }
        dayJobs.clear()
    }

    private fun cancelAll() {
        loadJob?.cancel()
        weekJob?.cancel()
        summaryJob?.cancel()
        cancelDayJobs()
        exchange.dismiss()
        _confirmation.value = null
        _comment.value = null
        _refreshing.value = false
        _statusText.value = null
    }
}
