package ir.mums.stufood.data.reservation

import ir.mums.stufood.util.JalaliCalendar
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Week arithmetic for the new menu. Weeks run Saturday..Friday and are keyed by their Saturday. */
object WeekMath {
    val TEHRAN: ZoneId = ZoneId.of("Asia/Tehran")

    fun today(): LocalDate = LocalDate.now(TEHRAN)

    /** The Saturday that starts the week containing [day]. */
    fun weekStart(day: LocalDate): LocalDate =
        day.with(TemporalAdjusters.previousOrSame(DayOfWeek.SATURDAY))

    fun currentWeekStart(): LocalDate = weekStart(today())

    /** The format the server expects for `weekStartDate`: ISO `yyyy-MM-dd`. */
    fun toServer(date: LocalDate): String = date.toString()

    /** Date of [dayIndex] (0 = Saturday) in the week starting at [weekStart]. */
    fun dateOf(weekStart: LocalDate, dayIndex: Int): LocalDate = weekStart.plusDays(dayIndex.toLong())

    /** "09/21 – 09/27" */
    fun jalaliRangeLabel(weekStart: LocalDate): String {
        fun j(d: LocalDate): String {
            val jalali = JalaliCalendar.gregorianToJalali(d.year, d.monthValue, d.dayOfMonth)
            return String.format(Locale.US, "%02d/%02d", jalali.month, jalali.day)
        }
        return "${j(weekStart)} – ${j(weekStart.plusDays(6))}"
    }
}
