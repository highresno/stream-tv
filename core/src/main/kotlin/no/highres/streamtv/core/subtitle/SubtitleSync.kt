package no.highres.streamtv.core.subtitle

import kotlin.math.abs

/**
 * Subtitle timing offset. A positive offset shows subtitles later, a negative one earlier.
 * The same offset is used on the phone and on the TV.
 */
object SubtitleSync {
    /** Largest offset the panel allows, either way. */
    const val MAX_MS = 10 * 60_000L

    /** Cues moved by [offsetMs]; cues that end before 0 are dropped, starts are clamped to 0. */
    fun shift(cues: List<Cue>, offsetMs: Long): List<Cue> {
        if (offsetMs == 0L) return cues
        return cues.mapNotNull { c ->
            val end = c.endMs + offsetMs
            if (end <= 0) null else Cue(maxOf(0, c.startMs + offsetMs), end, c.text)
        }
    }

    fun clamp(offsetMs: Long): Long = offsetMs.coerceIn(-MAX_MS, MAX_MS)

    /** Index of the cue whose start, with [offsetMs] applied, is nearest to [positionMs]; -1 if none. */
    fun nearestLine(cues: List<Cue>, offsetMs: Long, positionMs: Long): Int {
        if (cues.isEmpty()) return -1
        var best = 0
        var bestDist = Long.MAX_VALUE
        cues.forEachIndexed { i, c ->
            val d = abs(c.startMs + offsetMs - positionMs)
            if (d < bestDist) { best = i; bestDist = d }
        }
        return best
    }

    /** The offset that makes [cue] start exactly at [positionMs] ("this line was just spoken"). */
    fun offsetToStartAt(cue: Cue, positionMs: Long): Long = clamp(positionMs - cue.startMs)

    /** Step for one press of Earlier/Later; grows while the button is held (100 ms, then 250 ms, then 1 s). */
    fun stepForRepeat(repeat: Int): Long = when {
        repeat < 5 -> 100
        repeat < 15 -> 250
        else -> 1000
    }
}
