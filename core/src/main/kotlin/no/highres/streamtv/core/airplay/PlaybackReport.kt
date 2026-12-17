package no.highres.streamtv.core.airplay

/**
 * A timeline of one TV playback (stream preparation, the TV's requests to the phone and its
 * playback-info answers) that the person can copy when the TV fails to play.
 */
class PlaybackReport(private val header: String, private val clock: () -> Long = System::currentTimeMillis) {
    private val started = clock()
    private val lines = ArrayDeque<String>()
    private var dropped = 0

    @Synchronized
    fun note(text: String) {
        val t = (clock() - started) / 1000.0
        lines.addLast(String.format(java.util.Locale.US, "+%6.1fs %s", t, text))
        // Keep the start (setup) and the most recent lines.
        if (lines.size > MAX_LINES) { lines.removeAt(KEEP_HEAD); dropped++ }
    }

    @Synchronized
    fun describe(outcome: String): String = buildString {
        appendLine(header)
        appendLine("Outcome: $outcome")
        lines.forEachIndexed { i, l ->
            if (i == KEEP_HEAD && dropped > 0) appendLine("  … $dropped lines left out …")
            appendLine(l)
        }
    }.trimEnd()

    private companion object {
        const val MAX_LINES = 80
        const val KEEP_HEAD = 25
    }
}
