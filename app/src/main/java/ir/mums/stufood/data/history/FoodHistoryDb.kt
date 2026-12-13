package ir.mums.stufood.data.history

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

internal object HistoryTables {
    const val USERS = "history_users"
    const val FOODS = "history_foods"
}

/**
 * The local food history database (plain SQLite: no extra library, no annotation processor).
 *
 * Schema notes, for whoever builds the statistics later:
 *  - `history_users`  one row per student id: latest name and credit.
 *  - `history_foods`  one row per (student, meal slot, date). The newest sighting replaces
 *    the older one, but `first_seen_at` survives, and nothing is ever pruned: rows stay
 *    until the user clears the history.
 *  - `date` is Jalali "1405/09/21", zero padded, so ordering by it as text is chronological.
 *  - `state` is a [FoodState] name; `header_class`, `received` and `on_sale` keep the raw
 *    signals it was derived from.
 *
 * To change the schema: raise [VERSION] and add the migration to [onUpgrade]. Never drop
 * `history_foods` there; it is the one thing in the app that cannot be rebuilt.
 */
internal class FoodHistoryDb(context: Context) : SQLiteOpenHelper(context, NAME, null, VERSION) {

    init {
        // Readers (the history screen) never block the background writer.
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE ${HistoryTables.USERS} (
                user_id    TEXT PRIMARY KEY NOT NULL,
                name       TEXT,
                credit     TEXT,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE ${HistoryTables.FOODS} (
                user_id        TEXT    NOT NULL,
                meal_key       TEXT    NOT NULL,
                date           TEXT    NOT NULL,
                meal_id        INTEGER NOT NULL DEFAULT 0,
                meal_name      TEXT    NOT NULL,
                day_name       TEXT    NOT NULL DEFAULT '',
                food_id        INTEGER NOT NULL DEFAULT 0,
                food_name      TEXT    NOT NULL,
                self_name      TEXT,
                price_rial     INTEGER,
                state          TEXT    NOT NULL,
                header_class   TEXT,
                received       INTEGER NOT NULL DEFAULT 0,
                on_sale        INTEGER NOT NULL DEFAULT 0,
                from_buy_food  INTEGER NOT NULL DEFAULT 0,
                first_seen_at  INTEGER NOT NULL,
                seen_at        INTEGER NOT NULL,
                PRIMARY KEY (user_id, meal_key, date)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_foods_user_date ON ${HistoryTables.FOODS} (user_id, date)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            // v1 could save the week summary's "رزرو نشده" placeholder as the food of a
            // day that had NOTHING reserved (state RESERVED, inflating the meal count).
            // Purge those rows. The LIKE pattern covers the space / ZWNJ spelling variants
            // and prefixes like "غذایی رزرو نشده است"; no real food name matches it.
            db.delete(HistoryTables.FOODS, "food_name LIKE ?", arrayOf("%رزرو%نشده%"))
        }
        // Future migrations go here (ALTER TABLE ... ADD COLUMN). Never drop history_foods.
    }

    private companion object {
        const val NAME = "food_history.db"
        const val VERSION = 2
    }
}