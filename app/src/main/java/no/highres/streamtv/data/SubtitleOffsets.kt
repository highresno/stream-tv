package no.highres.streamtv.data

import android.content.Context

/** Subtitle timing offset in ms, remembered per video and subtitle (different files need different offsets). */
class SubtitleOffsets(context: Context) {
    private val prefs = context.getSharedPreferences("subtitle_offsets", Context.MODE_PRIVATE)

    private fun key(videoKey: String, subtitleKey: String) = "$videoKey|$subtitleKey"

    operator fun get(videoKey: String, subtitleKey: String?): Long =
        subtitleKey?.let { prefs.getLong(key(videoKey, it), 0L) } ?: 0L

    fun set(videoKey: String, subtitleKey: String, offsetMs: Long) {
        prefs.edit().apply { if (offsetMs == 0L) remove(key(videoKey, subtitleKey)) else putLong(key(videoKey, subtitleKey), offsetMs) }.apply()
    }
}
