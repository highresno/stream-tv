package no.highres.streamtv.update

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** One installed update, shown read-only under "Update history". [time] is epoch seconds. */
@Serializable
data class HistoryEntry(val time: Long, val channel: String, val sha: String, val notes: List<String>)

/** Updater state that must survive restarts: history, flagged commits, auto-update and what is being installed. */
class UpdateStore(context: Context) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    var autoUpdate: Boolean
        get() = prefs.getBoolean("auto_update", false)
        set(v) = prefs.edit().putBoolean("auto_update", v).apply()

    /** Commit this app ran last time; tells us at start that an update was installed. */
    var lastSha: String?
        get() = prefs.getString("last_sha", null)
        set(v) = prefs.edit().putString("last_sha", v).apply()

    /** The commit being installed and its notes, saved just before the install so history can be written after restart. */
    fun savePending(sha: String, notes: List<String>) {
        prefs.edit().putString("pending_sha", sha).putString("pending_notes", json.encodeToString(notes)).commit()
    }

    fun pendingNotes(sha: String): List<String>? =
        if (prefs.getString("pending_sha", null) == sha) runCatching { json.decodeFromString<List<String>>(prefs.getString("pending_notes", "[]")!!) }.getOrNull() else null

    var history: List<HistoryEntry>
        get() = runCatching { json.decodeFromString<List<HistoryEntry>>(prefs.getString("history", "[]")!!) }.getOrDefault(emptyList())
        set(v) = prefs.edit().putString("history", json.encodeToString(v.take(30))).apply()

    val flagged: Set<String> get() = prefs.getStringSet("flagged", emptySet())!!

    /** Marks a commit that crashed on launch. Written synchronously because the process is about to die. */
    fun flag(sha: String) {
        prefs.edit().putStringSet("flagged", flagged + sha).putString("crashed_sha", sha).commit()
    }

    /** The commit that crashed on launch last time, read once. */
    fun takeCrashed(): String? = prefs.getString("crashed_sha", null)?.also { prefs.edit().remove("crashed_sha").apply() }

    /** Experimental copies Stable's data once, on its first run. */
    var importedStableData: Boolean
        get() = prefs.getBoolean("imported_stable", false)
        set(v) = prefs.edit().putBoolean("imported_stable", v).apply()
}
