package ir.mums.stufood.data

import java.time.LocalTime

/**
 * The three moments (Tehran time) a daily reminder can fire at. One alarm per slot is always
 * pending while at least one reminder that uses the slot is switched on.
 */
enum class ReminderSlot(val time: LocalTime) {
    /** The night before a day: tells you about *tomorrow's* food. */
    NIGHT(LocalTime.of(21, 0)),

    /** The morning of a day: "you have nothing reserved today, buy food". */
    MORNING(LocalTime.of(8, 0)),

    /** Noon of a day: "go to the self, this is what you reserved". */
    NOON(LocalTime.of(12, 0))
}

/**
 * The four reminder flavours. Each one has its own on/off switch (see [UserPrefs]) and its
 * own mute, stored as "muted until" (an epoch day, exclusive): a reminder whose *fire date*
 * is before that day is swallowed.
 *
 * [id] is persisted in the mute keys and in notification intents, so never rename one.
 */
enum class DailyReminderKind(val id: String, val slot: ReminderSlot, val buy: Boolean) {
    NIGHT_BUY("night_buy", ReminderSlot.NIGHT, buy = true),
    NIGHT_RESERVED("night_reserved", ReminderSlot.NIGHT, buy = false),
    DAY_BUY("day_buy", ReminderSlot.MORNING, buy = true),
    DAY_RESERVED("day_reserved", ReminderSlot.NOON, buy = false);

    val night: Boolean get() = slot == ReminderSlot.NIGHT
    val fireTime: LocalTime get() = slot.time

    /** The daily twin of a night kind (what the night notification's mute button also silences). */
    val dailyTwin: DailyReminderKind? get() = when (this) {
        NIGHT_BUY -> DAY_BUY
        NIGHT_RESERVED -> DAY_RESERVED
        else -> null
    }

    companion object {
        val NIGHT: List<DailyReminderKind> = listOf(NIGHT_BUY, NIGHT_RESERVED)
        val DAY: List<DailyReminderKind> = listOf(DAY_BUY, DAY_RESERVED)
        fun fromId(id: String?): DailyReminderKind? = entries.firstOrNull { it.id == id }
    }
}
