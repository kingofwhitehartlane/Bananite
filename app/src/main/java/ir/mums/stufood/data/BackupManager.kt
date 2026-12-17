package ir.mums.stufood.data

import android.content.Context
import android.net.Uri
import android.util.Log
import ir.mums.stufood.BuildConfig
import ir.mums.stufood.data.history.FoodHistoryStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException

/** The three things that can be backed up, and the "all of them" choice. */
enum class BackupKind(
    val title: String,
    val subtitle: String,
    /** Part of the suggested file name. */
    val fileTag: String
) {
    ALL("All", "Settings, saved login and food history in one file", "all"),
    SETTINGS("Settings & preferences", "Theme, animations, notifications, haptics and the rest", "settings"),
    USER("User", "Saved student ID and password, and the food history ID", "user"),
    TABLE("Local history", "Every meal saved in the food history on this device", "table");

    val includesSettings get() = this == ALL || this == SETTINGS
    val includesUser get() = this == ALL || this == USER
    val includesTable get() = this == ALL || this == TABLE
}

/**
 * Builds, reads and applies backup files (one JSON document).
 *
 * ```
 * { "app": "Bananite", "format": 1, "appVersion": "...", "createdAt": <ms>,
 *   "contains": ["settings", "user", "table"],
 *   "settings": {...}, "user": {...}, "table": {"users": [...], "foods": [...]} }
 * ```
 * A file only has the sections that were chosen, and a restore only touches the sections it
 * finds. The user section holds the password in plain text, so the UI warns before writing it.
 */
object BackupManager {
    const val FORMAT = 1
    private const val APP = "Bananite"
    private const val TAG = "BackupManager"
    private const val MAX_BYTES = 32 * 1024 * 1024

    /** What a backup file holds, for the confirmation shown before it is applied. */
    data class Preview(
        val settings: Boolean,
        val user: Boolean,
        val table: Boolean,
        val meals: Int,
        val createdAt: Long,
        val appVersion: String
    )

    suspend fun build(kind: BackupKind, prefs: UserPrefs, history: FoodHistoryStore): JSONObject {
        val root = JSONObject()
            .put("app", APP)
            .put("format", FORMAT)
            .put("appVersion", BuildConfig.VERSION_NAME)
            .put("createdAt", System.currentTimeMillis())
        val contains = JSONArray()
        if (kind.includesSettings) {
            root.put("settings", prefs.exportSettings())
            contains.put("settings")
        }
        if (kind.includesUser) {
            root.put("user", prefs.exportUser())
            contains.put("user")
        }
        if (kind.includesTable) {
            root.put("table", history.exportTable())
            contains.put("table")
        }
        return root.put("contains", contains)
    }

    suspend fun write(context: Context, uri: Uri, json: JSONObject) = withContext(Dispatchers.IO) {
        // Serialise BEFORE opening the file: "wt" empties the target the moment it is opened, so
        // a failure while building the text would otherwise destroy the backup being overwritten.
        // Only small backups are pretty-printed; the table can be large.
        val text = if (json.has("table")) json.toString() else json.toString(2)
        val bytes = text.toByteArray(Charsets.UTF_8)
        // Never write a file that read() would refuse.
        if (bytes.size > MAX_BYTES) throw IOException("The backup is bigger than ${MAX_BYTES / (1024 * 1024)} MB")

        val out = context.contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("Couldn't open the file for writing")
        out.use {
            it.write(bytes)
            it.flush()
        }
    }

    /**
     * Reads and validates a backup file. Throws [IllegalArgumentException] with a message that is
     * safe to show when the file is not a usable Bananite backup.
     */
    suspend fun read(context: Context, uri: Uri): JSONObject = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Couldn't open the file")
        val bytes = ByteArrayOutputStream()
        input.use {
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val n = it.read(buffer)
                if (n < 0) break
                total += n
                require(total <= MAX_BYTES) { "That file is too big to be a Bananite backup." }
                bytes.write(buffer, 0, n)
            }
        }
        // Some editors save a UTF-8 byte-order mark, which the JSON parser would choke on.
        val text = bytes.toString(Charsets.UTF_8.name()).removePrefix("\uFEFF")
        val json = try {
            JSONObject(text)
        } catch (e: JSONException) {
            throw IllegalArgumentException("That isn't a Bananite backup file.", e)
        }
        require(json.optString("app") == APP) { "That isn't a Bananite backup file." }
        require(json.optInt("format", 0) in 1..FORMAT) {
            "That backup was made by a newer version of Bananite. Update the app and try again."
        }
        require(
            json.optJSONObject("settings") != null || json.optJSONObject("user") != null || json.optJSONObject("table") != null
        ) { "That backup file is empty." }
        json
    }

    fun preview(json: JSONObject) = Preview(
        settings = json.optJSONObject("settings") != null,
        user = json.optJSONObject("user") != null,
        table = json.optJSONObject("table") != null,
        meals = json.optJSONObject("table")?.optJSONArray("foods")?.length() ?: 0,
        createdAt = json.optLong("createdAt", 0L),
        appVersion = json.optString("appVersion", "")
    )

    /**
     * Applies every section the file has (settings first, so the user section's history ID wins).
     * Sections are independent: one that fails is reported, and the others are still applied.
     */
    suspend fun restore(json: JSONObject, prefs: UserPrefs, history: FoodHistoryStore): String {
        val done = ArrayList<String>()
        val failed = ArrayList<String>()

        json.optJSONObject("settings")?.let { section ->
            attempt("settings", failed) {
                prefs.importSettings(section)
                done += "settings"
            }
        }
        json.optJSONObject("user")?.let { section ->
            attempt("saved login & history ID", failed) {
                prefs.importUser(section)
                done += "saved login & history ID"
            }
        }
        json.optJSONObject("table")?.let { section ->
            attempt("local table", failed) {
                done += when (val meals = history.importTable(section)) {
                    0 -> "no new meals"
                    1 -> "1 meal"
                    else -> "$meals meals"
                }
            }
        }

        val parts = ArrayList<String>()
        if (done.isNotEmpty()) parts += "Restored: " + done.joinToString(", ")
        if (failed.isNotEmpty()) parts += "Couldn't restore: " + failed.joinToString(", ")
        return parts.joinToString(". ").ifEmpty { "Nothing to restore in that file" }
    }

    private suspend inline fun attempt(label: String, failed: MutableList<String>, block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w(TAG, "Restoring $label failed", t)
            failed += label
        }
    }
}


