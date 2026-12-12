package ir.mums.stufood.ui.screens.reservation.newmenu

import ir.mums.stufood.data.reservation.NewExchangeType
import ir.mums.stufood.data.reservation.NewFood
import ir.mums.stufood.data.reservation.NewReservationApi
import ir.mums.stufood.data.reservation.NewSellRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "NewExchange"

/**
 * State machine of the "تبادل غذا" (food exchange) dialog, mirroring the site's modal:
 * pick a kind (1/2/3), then — for kind 2 — a cafeteria and a food, or — for kind 3 — a
 * destination student, then confirm.
 *
 * Kept out of the ViewModel so each class stays small. All validation messages are the
 * site's own.
 */
internal class NewExchangeController(
    private val api: NewReservationApi,
    private val scope: CoroutineScope,
    /**
     * The server hands out a new `hashid` every time the foods are fetched, so the copy the
     * dialog was opened with can be stale by the time "ثبت تبادل" is pressed (pull-to-refresh,
     * week reload). This returns the newest copy of the same reservation.
     */
    private val freshFood: (dayIndex: Int, food: NewFood) -> NewFood,
    /** False while the day's foods are being reloaded (then [freshFood] has nothing to return). */
    private val isDayReady: (dayIndex: Int) -> Boolean,
    /** Called after a successful request so the host can reload the week. */
    private val onCompleted: (dayIndex: Int, message: String?) -> Unit
) {
    private val _state = MutableStateFlow<ExchangeDialogState?>(null)
    val state: StateFlow<ExchangeDialogState?> = _state

    private var job: Job? = null

    fun open(dayIndex: Int, date: String, food: NewFood, mealId: Int, types: List<NewExchangeType>) {
        job?.cancel()
        _state.value = ExchangeDialogState(
            dayIndex = dayIndex,
            date = date,
            food = food,
            mealId = mealId,
            types = types,
            type = types.firstOrNull()?.code ?: NewExchangeType.SWAP_WITH_POOL
        )
    }

    fun dismiss() {
        job?.cancel()
        _state.value = null
    }

    fun selectType(type: Int) {
        val s = _state.value ?: return
        if (s.busy || s.type == type) return
        job?.cancel()
        _state.value = s.copy(type = type, error = null, searchMessage = null, searchColor = null)
        if (type != NewExchangeType.SWAP_FOR_FOOD) return

        // Kind 2 needs the list of cafeterias the food can be swapped at.
        run(busy = true) {
            val selfs = api.fetchExchangeSelfs(s.mealId, s.food.id.toString(), s.date)
            update { it.copy(selfOptions = selfs, selfId = 0, foodOptions = emptyList(), foodChoiceId = 0) }
        }
    }

    fun selectSelf(selfId: Int) {
        val s = _state.value ?: return
        if (s.busy) return
        job?.cancel()
        _state.value = s.copy(selfId = selfId, foodOptions = emptyList(), foodChoiceId = 0, error = null)
        if (selfId <= 0) return
        run(busy = true) {
            val foods = api.fetchExchangeFoods(s.mealId, s.food.id.toString(), selfId, s.date)
            update { cur -> if (cur.selfId == selfId) cur.copy(foodOptions = foods) else cur }
        }
    }

    fun selectFood(foodId: Int) = update { it.copy(foodChoiceId = foodId, error = null) }

    fun updateStudentNumber(value: String) {
        if (value.length > MAX_STUDENT_NUMBER) return
        update { it.copy(studentNumber = value, error = null, searchMessage = null) }
    }

    fun searchStudent() {
        val s = _state.value ?: return
        val number = s.studentNumber.trim()
        if (number.isEmpty()) {
            update { it.copy(searchMessage = "شماره دانشجویی مقصد را وارد نمایید.", searchColor = "red") }
            return
        }
        run(busy = true) {
            val r = api.searchDestinationStudent(number, s.food.id.toString(), s.date, s.mealId, s.type)
            update {
                it.copy(
                    searchMessage = r?.message ?: "خطا در جستجوی دانشجوی مقصد.",
                    searchColor = if (r == null) "red" else r.color
                )
            }
        }
    }

    fun confirm() {
        val s = _state.value ?: return
        if (s.busy) return
        if (!isDayReady(s.dayIndex)) {
            update { it.copy(error = "غذاها در حال بارگذاری است؛ چند لحظه بعد دوباره تلاش کنید.") }
            return
        }
        val number = s.studentNumber.trim()
        val food = freshFood(s.dayIndex, s.food)

        val problem = when {
            food.bsid <= 0 -> "شناسه غذای رزرو شده معتبر نیست."
            s.type == NewExchangeType.SWAP_FOR_FOOD && s.selfId <= 0 -> "لطفاً سلف را انتخاب نمایید."
            s.type == NewExchangeType.SWAP_FOR_FOOD && s.foodChoiceId <= 0 ->
                "لطفاً غذای موردنظر برای معاوضه را انتخاب نمایید."
            s.type == NewExchangeType.SWAP_WITH_STUDENT && number.isEmpty() ->
                "لطفاً شماره دانشجویی مقصد را وارد نمایید."
            else -> null
        }
        if (problem != null) {
            update { it.copy(error = problem) }
            return
        }

        val request = NewSellRequest(
            bsid = food.bsid,
            foodId = food.id.toString(),
            hashId = food.hashId,
            type = s.type,
            destSelfId = if (s.type == NewExchangeType.SWAP_FOR_FOOD) s.selfId else 0,
            foodForExchangeId = if (s.type == NewExchangeType.SWAP_FOR_FOOD) s.foodChoiceId else 0,
            targetStudentNumber = number
        )
        run(busy = true) {
            val result = api.sellFood(request)
            if (result.success) {
                _state.value = null
                onCompleted(s.dayIndex, result.message ?: "درخواست با موفقیت ثبت شد.")
            } else {
                update { it.copy(error = result.message ?: "ثبت درخواست انجام نشد.") }
            }
        }
    }

    private inline fun update(crossinline transform: (ExchangeDialogState) -> ExchangeDialogState) {
        _state.update { cur -> cur?.let(transform) }
    }

    /**
     * Runs [block] with the dialog's busy flag raised; failures become an inline error.
     * Starting a new run cancels the previous one, and a cancelled run must not clear the
     * busy flag the newer run just raised — hence the identity check in `finally`.
     */
    private fun run(busy: Boolean, block: suspend () -> Unit) {
        job?.cancel()
        if (busy) update { it.copy(busy = true, error = null) }
        val mine = scope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                val message = t.toUserMessage(TAG)
                update { it.copy(error = message) }
            } finally {
                if (job === coroutineContext[Job]) update { it.copy(busy = false) }
            }
        }
        job = mine
        mine.start()
    }

    private companion object {
        const val MAX_STUDENT_NUMBER = 14   // the site's input has maxlength=14
    }
}
