package no.highres.streamtv.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class Progress(val positionSec: Double, val durationSec: Double, val updatedAt: Long, val finished: Boolean = false) {
    val fraction: Float get() = if (durationSec > 0) (positionSec / durationSec).toFloat().coerceIn(0f, 1f) else 0f
    val isStarted: Boolean get() = !finished && positionSec > 30
}

/** Where each file was left, keyed by file path. Stored as JSON in app storage. */
class WatchProgress(context: Context) {
    private val file = File(context.filesDir, "progress.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val _all = MutableStateFlow(load())
    val all: StateFlow<Map<String, Progress>> = _all

    private fun load(): Map<String, Progress> =
        runCatching { json.decodeFromString<Map<String, Progress>>(file.readText()) }.getOrDefault(emptyMap())

    operator fun get(path: String): Progress? = _all.value[path]

    @Synchronized
    fun save(path: String, positionSec: Double, durationSec: Double) {
        if (durationSec <= 0) return
        val finished = positionSec >= durationSec * 0.92 || durationSec - positionSec < 180
        val next = _all.value + (path to Progress(positionSec, durationSec, System.currentTimeMillis(), finished))
        _all.value = next
        runCatching { file.writeText(json.encodeToString(next)) }
    }
}
