package ir.mums.stufood.data.history

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.os.Process
import android.util.Log
import ir.mums.stufood.data.UserPrefs
import ir.mums.stufood.service.LowCreditReminder
import ir.mums.stufood.util.FoodMatcher
import ir.mums.stufood.util.JalaliCalendar
import ir.mums.stufood.util.normalizePersianDigits
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

private const val TAG = "FoodHistory"

/**
 * The local food history: what the reservation menu showed, kept on the device.
 *
 * ── Whose history is saved ─────────────────────────────────────────────────────────
 * Only one student is tracked: the custom history id if one is set (Food History → the
 * ID button on the profile card), otherwise the student whose login is remembered
 * on this device. Data of anybody else who happens to be logged in is ignored.
 *
 * ── Never slows the app down ───────────────────────────────────────────────────────
 * Every write is queued on ONE dedicated thread at background priority, so the screens
 * only pay for building a tiny snapshot and handing it over. Writes run in the order they
 * were queued, each in a single transaction. Reads (the history screen) use the IO pool.
 *
 * ── What is kept ───────────────────────────────────────────────────────────────────
 * The newest sighting of every (student, meal, date) replaces the older one. Nothing is
 * deleted automatically except a *future* reservation the student has cancelled; past days
 * stay for good (see [FoodHistoryDb]).
 */
class FoodHistoryStore(
    context: Context,
    private val prefs: UserPrefs,
    /** Current login session number; a login made in an older session no longer counts. */
    private val currentEpoch: () -> Int
) {
    private val appContext = context.applicationContext
    private val helper by lazy { FoodHistoryDb(appContext) }

    private val executor = Executors.newSingleThreadExecutor { task ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            task.run()
        }, "FoodHistory-writer").apply { isDaemon = true }
    }
    private val scope = CoroutineScope(SupervisorJob() + executor.asCoroutineDispatcher())

    private val _revision = MutableStateFlow(0)
    /** Goes up after every change to the stored data; screens reload when it moves. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    /** The student id whose history is being saved right now ("" = nobody). */
    val trackedUserId: Flow<String> =
        combine(prefs.historyCustomUserId, prefs.username) { custom, saved ->
            normalizeId(custom).ifEmpty { normalizeId(saved) }
        }.distinctUntilChanged()

    /** Number of meals stored (all students). */
    val entryCount: Flow<Int> = revision.map { countRows() }.distinctUntilChanged()

    @Volatile
    private var sessionUser: Pair<String, Int>? = null

    /** Called on a successful login: the id typed there belongs to the current session. */
    fun setSessionUser(userId: String) {
        sessionUser = normalizeId(userId) to currentEpoch()
    }

    private fun sessionUserNow(): String? =
        sessionUser?.takeIf { it.second == currentEpoch() }?.first?.takeIf { it.isNotEmpty() }

    // ------------------------------------------------------------------ reminders

    /**
     * What the reminders need to know about [date]: reserved (with the meals), not reserved
     * (no row at all), or nothing worth a reminder. Reads the tracked student's rows only.
     * Never throws; any trouble reads as [ReminderDayStatus.NoData] so a reminder never lies.
     */
    suspend fun reminderStatus(date: LocalDate): ReminderDayStatus = withContext(Dispatchers.IO) {
        try {
            val userId = trackedUserId.first()
            if (userId.isEmpty()) return@withContext ReminderDayStatus.NoData
            val db = helper.readableDatabase
            val hasHistory = db.rawQuery(
                "SELECT 1 FROM ${HistoryTables.FOODS} WHERE user_id = ? COLLATE NOCASE LIMIT 1",
                arrayOf(userId)
            ).use { it.moveToFirst() }
            // A brand new install has not seen a single menu yet: don't claim "nothing reserved".
            if (!hasHistory) return@withContext ReminderDayStatus.NoData

            val lastSync = db.rawQuery(
                "SELECT MAX(updated_at) FROM ${HistoryTables.USERS} WHERE user_id = ? COLLATE NOCASE",
                arrayOf(userId)
            ).use { if (it.moveToFirst()) it.getLong(0) else 0L }
            if (System.currentTimeMillis() - lastSync > 7L * 24 * 60 * 60 * 1000) {
                return@withContext ReminderDayStatus.NoData
            }

            val key = JalaliCalendar.gregorianToJalali(date.year, date.monthValue, date.dayOfMonth).format()
            var rows = 0
            val reserved = ArrayList<ReservedMeal>()
            db.query(
                HistoryTables.FOODS, arrayOf("meal_name", "food_name", "self_name", "state"),
                "user_id = ? COLLATE NOCASE AND date = ?", arrayOf(userId, key),
                null, null, "meal_id ASC"
            ).use { c ->
                while (c.moveToNext()) {
                    rows++
                    if (FoodState.fromStored(c.getString(3)) == FoodState.RESERVED) {
                        reserved += ReservedMeal(
                            mealName = c.getString(0).orEmpty(),
                            foodName = c.getString(1).orEmpty(),
                            selfName = if (c.isNull(2)) null else c.getString(2)
                        )
                    }
                }
            }
            when {
                reserved.isNotEmpty() -> ReminderDayStatus.Reserved(reserved)
                rows == 0 -> ReminderDayStatus.NotReserved
                else -> ReminderDayStatus.NothingPending
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w(TAG, "Couldn't read the day status for the reminders", t)
            ReminderDayStatus.NoData
        }
    }

    // ------------------------------------------------------------------ writing

    /** Saves what the reservation menu shows. Returns immediately; the work happens in the background. */
    fun recordWeek(snapshot: HistorySnapshot) {
        scope.launch {
            try {
                val parsed = parseStudentLabel(snapshot.studentLabel)
                val userId = resolveTarget(parsed.number) ?: return@launch
                writeSnapshot(userId, parsed.name, snapshot)
                bump()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "Couldn't save the reservation menu to the food history", t)
            }
        }
    }

    /**
     * Saves a balance that was just fetched from the site, then runs the low-credit check.
     * This is the only live writer of the credit column, so a screen holding an older balance
     * can't overwrite a newer one. It leaves `updated_at` alone: a fresh balance says nothing
     * about how fresh the saved meals are, which is what the daily reminders read it for.
     */
    fun recordCredit(studentLabel: String?, credit: String?) {
        if (credit.isNullOrBlank()) return
        scope.launch {
            try {
                val userId = resolveTarget(parseStudentLabel(studentLabel).number) ?: return@launch
                val db = helper.writableDatabase
                val values = ContentValues().apply { put("credit", credit) }
                if (db.update(HistoryTables.USERS, values, "user_id = ?", arrayOf(userId)) == 0) {
                    values.put("user_id", userId)
                    values.put("updated_at", 0L)
                    db.insertWithOnConflict(HistoryTables.USERS, null, values, SQLiteDatabase.CONFLICT_IGNORE)
                }
                bump()
                LowCreditReminder.check(appContext)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "Couldn't save the credit", t)
            }
        }
    }

    /** The tracked student's saved credit, or null if there is none. */
    suspend fun storedCredit(): String? = withContext(Dispatchers.IO) {
        val userId = trackedUserId.first()
        if (userId.isEmpty()) null
        else queryUser(helper.readableDatabase, "user_id = ? COLLATE NOCASE", arrayOf(userId))?.credit
    }

    /**
     * Saves a food bought on the Buy Food page. It is flagged `from_buy_food` until the
     * reservation menu has shown that date (see [writeSnapshot]).
     */
    fun recordPurchase(
        date: String,
        mealName: String,
        foodName: String,
        selfName: String?,
        priceRial: Long?,
        studentName: String?
    ) {
        scope.launch {
            try {
                val userId = resolveTarget(null) ?: return@launch
                val jalali = JalaliCalendar.parse(date) ?: return@launch
                val meal = mealName.trim().ifEmpty { return@launch }
                val food = foodName.trim().ifEmpty { return@launch }
                val now = System.currentTimeMillis()
                val db = helper.writableDatabase
                db.beginTransaction()
                try {
                    upsertUser(db, userId, studentName?.trim()?.ifEmpty { null }, null, now)
                    val mealKey = mealKeyOf(meal)
                    val existing = readExisting(db, userId, mealKey, jalali.format())
                    putFood(
                        db,
                        FoodRow(
                            userId = userId, mealKey = mealKey, mealName = meal,
                            mealId = existing?.mealId ?: 0,
                            date = jalali.format(),
                            dayName = JalaliCalendar.weekdayName(jalali.year, jalali.month, jalali.day),
                            foodId = 0, foodName = food, selfName = selfName?.trim()?.ifEmpty { null },
                            priceRial = priceRial, state = FoodState.RESERVED, headerClass = null,
                            received = false, onSale = false, fromBuyFood = true,
                            firstSeenAt = existing?.firstSeenAt ?: now, seenAt = now
                        )
                    )
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                bump()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "Couldn't save the bought food to the food history", t)
            }
        }
    }

    /** Deletes every saved meal and student. */
    fun clearAll() {
        scope.launch {
            try {
                val db = helper.writableDatabase
                db.beginTransaction()
                try {
                    db.delete(HistoryTables.FOODS, null, null)
                    db.delete(HistoryTables.USERS, null, null)
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                bump()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "Couldn't clear the food history", t)
            }
        }
    }

    private fun bump() = _revision.update { it + 1 }

    // ------------------------------------------------------------------ backup / restore

    // Only these columns are ever read from a backup file. Column names go straight into the
    // INSERT statement, so a file must never be able to name one that is not ours.
    private val userColumns = setOf("user_id", "name", "credit", "updated_at")
    private val foodColumns = setOf(
        "user_id", "meal_key", "date", "meal_id", "meal_name", "day_name", "food_id", "food_name",
        "self_name", "price_rial", "state", "header_class", "received", "on_sale", "from_buy_food",
        "first_seen_at", "seen_at"
    )

    /** Every student and every saved meal, as raw table rows: {"users": [...], "foods": [...]}. */
    suspend fun exportTable(): JSONObject = withContext(Dispatchers.IO) {
        val db = helper.readableDatabase
        JSONObject()
            .put("users", dumpTable(db, HistoryTables.USERS))
            .put("foods", dumpTable(db, HistoryTables.FOODS))
    }

    private fun dumpTable(db: SQLiteDatabase, table: String): JSONArray {
        val rows = JSONArray()
        db.query(table, null, null, null, null, null, null).use { c ->
            val names = c.columnNames
            while (c.moveToNext()) {
                val row = JSONObject()
                for (i in names.indices) {
                    when (c.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> row.put(names[i], JSONObject.NULL)
                        Cursor.FIELD_TYPE_INTEGER -> row.put(names[i], c.getLong(i))
                        Cursor.FIELD_TYPE_FLOAT -> row.put(names[i], c.getDouble(i))
                        else -> row.put(names[i], c.getString(i))
                    }
                }
                rows.put(row)
            }
        }
        return rows
    }

    /**
     * Merges a backup made by [exportTable] into the database. A row is only written when the
     * file's copy is newer than what is stored (or nothing is stored), and nothing is ever
     * deleted, so restoring an old file cannot cost the meals saved since. Runs on the writer
     * thread like every other write. Returns how many meal rows were added or updated.
     */
    suspend fun importTable(json: JSONObject): Int = scope.async {
        val db = helper.writableDatabase
        var meals = 0
        db.beginTransaction()
        try {
            mergeRows(db, HistoryTables.USERS, userColumns, listOf("user_id"), "updated_at", json.optJSONArray("users"))
            meals = mergeRows(
                db, HistoryTables.FOODS, foodColumns, listOf("user_id", "meal_key", "date"), "seen_at",
                json.optJSONArray("foods")
            ) { v ->
                !isNotReservedLabel(v.getAsString("food_name").orEmpty()) &&
                    DATE_KEY.matches(v.getAsString("date").orEmpty())
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        bump()
        meals
    }.await()

    private val DATE_KEY = Regex("""\d{4}/\d{2}/\d{2}""")

    private fun mergeRows(
        db: SQLiteDatabase,
        table: String,
        columns: Set<String>,
        keyColumns: List<String>,
        stampColumn: String,
        rows: JSONArray?,
        accept: (ContentValues) -> Boolean = { true }
    ): Int {
        if (rows == null) return 0
        var changed = 0
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val values = ContentValues()
            for (col in columns) {
                if (!row.has(col) || row.isNull(col)) continue
                when (val v = row.get(col)) {
                    is Int -> values.put(col, v.toLong())
                    is Long -> values.put(col, v)
                    is Double -> values.put(col, v)
                    is Boolean -> values.put(col, if (v) 1L else 0L)
                    is String -> values.put(col, v)
                    else -> Unit
                }
            }
            values.getAsString("user_id")?.let { values.put("user_id", normalizeId(it)) }
            if (keyColumns.any { values.getAsString(it).isNullOrEmpty() }) continue
            if (!accept(values)) continue

            val where = keyColumns.joinToString(" AND ") { "$it = ?" }
            val args = keyColumns.map { values.getAsString(it) }.toTypedArray()
            val stored = db.query(table, arrayOf(stampColumn), where, args, null, null, null, "1")
                .use { c -> if (c.moveToFirst()) c.getLong(0) else null }
            val incoming = values.getAsLong(stampColumn) ?: 0L
            if (stored != null && stored >= incoming) continue

            val ok = if (stored != null) db.update(table, values, where, args) > 0
            else db.insertWithOnConflict(table, null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L
            if (ok) changed++
        }
        return changed
    }

    /**
     * The student this data may be saved for, or null to save nothing.
     *
     * [pageStudentId] is the number the reservation page itself shows. It, and the id used
     * at login, are the evidence of who is really logged in; whichever of them exist must
     * agree with the tracked id. With no evidence at all the saved login is trusted (it is
     * the account the app logs in with), a custom id is not.
     */
    private suspend fun resolveTarget(pageStudentId: String?): String? {
        val custom = normalizeId(prefs.historyCustomUserId.first())
        val saved = normalizeId(prefs.username.first())
        val tracked = custom.ifEmpty { saved }
        if (tracked.isEmpty()) return null
        val evidence = listOfNotNull(pageStudentId?.let { normalizeId(it) }, sessionUserNow()).filter { it.isNotEmpty() }
        return when {
            evidence.isEmpty() -> tracked.takeIf { custom.isEmpty() }
            evidence.any { it.equals(tracked, ignoreCase = true) } -> tracked
            else -> null
        }
    }

    private fun writeSnapshot(userId: String, studentName: String?, s: HistorySnapshot) {
        val now = System.currentTimeMillis()
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            upsertUser(db, userId, studentName, s.credit?.trim()?.ifEmpty { null }, now)
            val mealName = s.mealName.trim()
            if (mealName.isNotEmpty()) {
                val mealKey = mealKeyOf(mealName)
                for (day in s.days) {
                    val date = canonicalDate(day.date) ?: continue
                    // The summary's "رزرو نشده" placeholder is NOT a food: treat it exactly
                    // like a day with nothing reserved (last line of defence — the snapshot
                    // builder already filters it, and the v2 migration purged old rows).
                    val name = day.foodName?.trim()?.ifEmpty { null }
                        ?.takeIf { !isNotReservedLabel(it) }
                    if (name != null) {
                        val existing = readExisting(db, userId, mealKey, date)
                        putFood(
                            db,
                            FoodRow(
                                userId = userId, mealKey = mealKey, mealName = mealName,
                                mealId = s.mealIdOr(existing?.mealId),
                                date = date, dayName = day.dayName.trim(),
                                foodId = day.foodId, foodName = name,
                                selfName = day.selfName?.trim()?.ifEmpty { null },
                                priceRial = day.priceRial,
                                state = stateOf(day), headerClass = day.headerClass,
                                received = day.received, onSale = day.onSale,
                                // The reservation menu has now shown this day: not "from buy food" any more.
                                fromBuyFood = false,
                                firstSeenAt = existing?.firstSeenAt ?: now, seenAt = now
                            )
                        )
                        dropMatchingPurchases(db, userId, mealKey, date)
                    } else if (!day.isPast) {
                        // A future day with nothing reserved: the reservation was cancelled.
                        // A purchase that the menu simply hasn't caught up with is kept.
                        db.delete(
                            HistoryTables.FOODS,
                            "user_id = ? AND meal_key = ? AND date = ? AND from_buy_food = 0",
                            arrayOf(userId, mealKey, date)
                        )
                    }
                    // A past day with nothing reserved: keep whatever is stored.
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun HistorySnapshot.mealIdOr(existing: Int?): Int = mealId.takeIf { it > 0 } ?: existing ?: 0

    private fun stateOf(day: HistoryDaySnapshot): FoodState = when {
        day.received || day.headerClass == HEADER_RECEIVED -> FoodState.RECEIVED
        day.headerClass == HEADER_NOT_RECEIVED -> FoodState.NOT_RECEIVED
        day.onSale -> FoodState.ON_SALE
        else -> FoodState.RESERVED
    }

    /**
     * A purchase row is keyed by the Buy Food page's meal label, the reservation menu's by
     * its own meal name. When they spell the meal differently the same day would end up
     * twice, so a purchase row for the same date and a similar meal is dropped once the
     * menu has shown the real reservation.
     */
    private fun dropMatchingPurchases(db: SQLiteDatabase, userId: String, mealKey: String, date: String) {
        val stale = ArrayList<String>()
        db.query(
            HistoryTables.FOODS, arrayOf("meal_key"),
            "user_id = ? AND date = ? AND from_buy_food = 1 AND meal_key != ?",
            arrayOf(userId, date, mealKey), null, null, null
        ).use { c ->
            while (c.moveToNext()) {
                val other = c.getString(0)
                if (other.contains(mealKey) || mealKey.contains(other)) stale += other
            }
        }
        stale.forEach {
            db.delete(HistoryTables.FOODS, "user_id = ? AND meal_key = ? AND date = ?", arrayOf(userId, it, date))
        }
    }

    private fun upsertUser(db: SQLiteDatabase, userId: String, name: String?, credit: String?, now: Long) {
        val insert = ContentValues().apply {
            put("user_id", userId); put("updated_at", now)
            if (name != null) put("name", name)
            if (credit != null) put("credit", credit)
        }
        // INSERT-or-update by hand: UPSERT syntax needs SQLite 3.24, newer than Android 8-10 ship.
        if (db.insertWithOnConflict(HistoryTables.USERS, null, insert, SQLiteDatabase.CONFLICT_IGNORE) == -1L) {
            val update = ContentValues().apply {
                put("updated_at", now)
                if (name != null) put("name", name)
                if (credit != null) put("credit", credit)
            }
            db.update(HistoryTables.USERS, update, "user_id = ?", arrayOf(userId))
        }
    }

    private class Existing(val mealId: Int, val firstSeenAt: Long)

    private fun readExisting(db: SQLiteDatabase, userId: String, mealKey: String, date: String): Existing? =
        db.query(
            HistoryTables.FOODS, arrayOf("meal_id", "first_seen_at"),
            "user_id = ? AND meal_key = ? AND date = ?", arrayOf(userId, mealKey, date),
            null, null, null
        ).use { c -> if (c.moveToFirst()) Existing(c.getInt(0), c.getLong(1)) else null }

    private class FoodRow(
        val userId: String, val mealKey: String, val mealName: String, val mealId: Int,
        val date: String, val dayName: String, val foodId: Int, val foodName: String,
        val selfName: String?, val priceRial: Long?, val state: FoodState, val headerClass: String?,
        val received: Boolean, val onSale: Boolean, val fromBuyFood: Boolean,
        val firstSeenAt: Long, val seenAt: Long
    )

    private fun putFood(db: SQLiteDatabase, r: FoodRow) {
        val cv = ContentValues().apply {
            put("user_id", r.userId); put("meal_key", r.mealKey); put("date", r.date)
            put("meal_id", r.mealId); put("meal_name", r.mealName); put("day_name", r.dayName)
            put("food_id", r.foodId); put("food_name", r.foodName)
            put("self_name", r.selfName); put("price_rial", r.priceRial)
            put("state", r.state.name); put("header_class", r.headerClass)
            put("received", if (r.received) 1 else 0); put("on_sale", if (r.onSale) 1 else 0)
            put("from_buy_food", if (r.fromBuyFood) 1 else 0)
            put("first_seen_at", r.firstSeenAt); put("seen_at", r.seenAt)
        }
        db.insertWithOnConflict(HistoryTables.FOODS, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ------------------------------------------------------------------ reading

    /**
     * The history to show. With [trackedUserId] set it is that student's (possibly empty);
     * with none (login forgotten) it is the most recently updated student's, so the saved
     * data stays reachable.
     */
    suspend fun load(trackedUserId: String): FoodHistoryData = withContext(Dispatchers.IO) {
        val db = helper.readableDatabase
        val user = if (trackedUserId.isNotEmpty()) queryUser(db, "user_id = ?", arrayOf(trackedUserId))
        else queryUser(db, null, null)
        if (user == null) return@withContext FoodHistoryData(null, emptyList())
        val entries = ArrayList<FoodHistoryEntry>()
        db.query(
            HistoryTables.FOODS, null, "user_id = ?", arrayOf(user.id),
            null, null, "date DESC, meal_id ASC"
        ).use { c -> while (c.moveToNext()) entries += c.toEntry() }
        FoodHistoryData(user, entries)
    }

    private fun queryUser(db: SQLiteDatabase, where: String?, args: Array<String>?): FoodHistoryUser? =
        db.query(HistoryTables.USERS, null, where, args, null, null, "updated_at DESC", "1").use { c ->
            if (!c.moveToFirst()) null
            else FoodHistoryUser(
                id = c.getString(c.getColumnIndexOrThrow("user_id")),
                name = c.getStringOrNull("name"),
                credit = c.getStringOrNull("credit"),
                updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
            )
        }

    private suspend fun countRows(): Int = withContext(Dispatchers.IO) {
        try {
            helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM ${HistoryTables.FOODS}", null)
                .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        } catch (t: Throwable) {
            Log.w(TAG, "Couldn't count the food history", t)
            0
        }
    }

    private fun Cursor.getStringOrNull(column: String): String? {
        val i = getColumnIndexOrThrow(column)
        return if (isNull(i)) null else getString(i)
    }

    private fun Cursor.toEntry(): FoodHistoryEntry {
        fun int(col: String) = getInt(getColumnIndexOrThrow(col))
        fun long(col: String) = getLong(getColumnIndexOrThrow(col))
        fun str(col: String) = getString(getColumnIndexOrThrow(col))
        val priceIndex = getColumnIndexOrThrow("price_rial")
        return FoodHistoryEntry(
            userId = str("user_id"), mealKey = str("meal_key"), mealName = str("meal_name"),
            mealId = int("meal_id"), date = str("date"), dayName = str("day_name"),
            foodId = int("food_id"), foodName = str("food_name"),
            selfName = getStringOrNull("self_name"),
            priceRial = if (isNull(priceIndex)) null else getLong(priceIndex),
            state = FoodState.fromStored(str("state")),
            headerClass = getStringOrNull("header_class"),
            received = int("received") == 1, onSale = int("on_sale") == 1,
            fromBuyFood = int("from_buy_food") == 1,
            firstSeenAt = long("first_seen_at"), seenAt = long("seen_at")
        )
    }

    // ------------------------------------------------------------------ helpers

    companion object {
        private const val HEADER_RECEIVED = "RecivedFood"       // sic: the site's own spelling
        private const val HEADER_NOT_RECEIVED = "NotRecivedFood"

        /** Student ids compared and stored as plain ASCII text, whatever digits the user typed. */
        fun normalizeId(raw: String): String = normalizePersianDigits(raw).trim()

        /** The same meal gets the same key on every screen, however it is spelled. */
        fun mealKeyOf(mealName: String): String =
            FoodMatcher.normalize(mealName).ifEmpty { mealName.trim() }

        /** "1405/9/5" or Persian digits -> "1405/09/05". Null if it is not a date. */
        fun canonicalDate(raw: String): String? = JalaliCalendar.parse(raw)?.format()

        class StudentLabel(val number: String?, val name: String?)

        /**
         * The reservation page shows "full name" followed by the student number. Takes the
         * last run of 4+ digits as the number and the rest as the name; a label without a
         * number is all name.
         */
        fun parseStudentLabel(label: String?): StudentLabel {
            val text = label?.let(::normalizePersianDigits)?.trim().orEmpty()
            if (text.isEmpty()) return StudentLabel(null, null)
            val match = Regex("\\d{4,}").findAll(text).lastOrNull()
                ?: return StudentLabel(null, text)
            val name = (text.removeRange(match.range))
                .trim { it.isWhitespace() || it in "-–—:()[]،,|/" }
                .ifEmpty { null }
            return StudentLabel(match.value, name)
        }
    }
}
