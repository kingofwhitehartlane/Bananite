package ir.mums.stufood.data

import android.content.Context
import android.net.Uri
import ir.mums.stufood.BuildConfig
import ir.mums.stufood.data.history.FoodHistoryStore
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
    TABLE("Local table", "Every meal saved in the food history on this device", "table");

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
        // "wt" truncates, so overwriting an existing file never leaves old bytes at the end.
        val out = context.contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("Couldn't open the file for writing")
        out.use { it.write(json.toString(2).toByteArray(Charsets.UTF_8)) }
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
        val json = try {
            JSONObject(bytes.toString(Charsets.UTF_8.name()))
        } catch (e: JSONException) {
            throw IllegalArgumentException("That isn't a Bananite backup file.", e)
        }
        require(json.optString("app") == APP) { "That isn't a Bananite backup file." }
        require(json.optInt("format", 0) in 1..FORMAT) {
            "That backup was made by a newer version of Bananite. Update the app and try again."
        }
        require(json.optJSONObject("settings") != null || json.optJSONObject("user") != null || json.optJSONObject("table") != null) {
            "That backup file is empty."
        }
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

    /** Applies every section the file has (settings first, so the user section's history ID wins). */
    suspend fun restore(json: JSONObject, prefs: UserPrefs, history: FoodHistoryStore): String {
        val done = ArrayList<String>()
        json.optJSONObject("settings")?.let {
            prefs.importSettings(it)
            done += "settings"
        }
        json.optJSONObject("user")?.let {
            prefs.importUser(it)
            done += "saved login & history ID"
        }
        json.optJSONObject("table")?.let {
            val meals = history.importTable(it)
            done += if (meals == 1) "1 meal" else "$meals meals"
        }
        return if (done.isEmpty()) "Nothing to restore in that file" else "Restored: " + done.joinToString(", ")
    }
}
