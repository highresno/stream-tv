package no.highres.streamtv.core.subtitle

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

data class Cue(val startMs: Long, val endMs: Long, val text: String)

/** Reads .srt (and plain WebVTT) files and writes WebVTT for HLS. */
object Subtitles {
    private val timeRe = Regex("""(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})""")
    private val shortTimeRe = Regex("""(\d{2}):(\d{2})[.](\d{3})\s*-->\s*(\d{2}):(\d{2})[.](\d{3})""")

    /** UTF-8 (with or without BOM), UTF-16 with BOM, otherwise Windows-1252, which covers æøå in older Nordic files. */
    fun decode(bytes: ByteArray): String {
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        val start = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) 3 else 0
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, start, bytes.size - start)).toString()
        } catch (e: CharacterCodingException) {
            String(bytes, Charset.forName("windows-1252"))
        }
    }

    fun parse(text: String): List<Cue> {
        val cues = ArrayList<Cue>()
        val blocks = text.replace("\r\n", "\n").replace('\r', '\n').split(Regex("\n\\s*\n"))
        for (block in blocks) {
            val lines = block.trim('\n').lines()
            val idx = lines.indexOfFirst { it.contains("-->") }
            if (idx < 0) continue
            val (start, end) = parseTimes(lines[idx]) ?: continue
            val body = lines.drop(idx + 1).joinToString("\n").trim()
            if (body.isNotEmpty() && end > start) cues.add(Cue(start, end, body))
        }
        return cues.sortedBy { it.startMs }
    }

    private fun parseTimes(line: String): Pair<Long, Long>? {
        timeRe.find(line)?.let { m ->
            val g = m.groupValues.drop(1).map { it }
            return ms(g[0], g[1], g[2], g[3]) to ms(g[4], g[5], g[6], g[7])
        }
        shortTimeRe.find(line)?.let { m ->
            val g = m.groupValues.drop(1)
            return ms("0", g[0], g[1], g[2]) to ms("0", g[3], g[4], g[5])
        }
        return null
    }

    private fun ms(h: String, m: String, s: String, frac: String): Long =
        ((h.toLong() * 60 + m.toLong()) * 60 + s.toLong()) * 1000 + frac.padEnd(3, '0').take(3).toLong()

    /**
     * WebVTT for a stream that starts [offsetMs] into the film: cues are shifted so they line up with
     * the HLS timeline, and X-TIMESTAMP-MAP maps them 1:1 onto it.
     */
    fun toWebVtt(cues: List<Cue>, offsetMs: Long = 0): String {
        val sb = StringBuilder("WEBVTT\nX-TIMESTAMP-MAP=MPEGTS:0,LOCAL:00:00:00.000\n\n")
        for (c in cues) {
            val end = c.endMs - offsetMs
            if (end <= 0) continue
            sb.append(vttTime(maxOf(0, c.startMs - offsetMs))).append(" --> ").append(vttTime(end)).append('\n')
            sb.append(cleanText(c.text)).append("\n\n")
        }
        return sb.toString()
    }

    /** Keeps <i>, <b>, <u>; drops font tags and ASS override blocks like {\an8}. */
    internal fun cleanText(t: String): String =
        t.replace(Regex("""\{\\[^}]*\}"""), "")
            .replace(Regex("""</?font[^>]*>""", RegexOption.IGNORE_CASE), "")
            .replace("&", "&amp;")
            .replace(Regex("""<(?!/?[ibu]>)"""), "&lt;")

    private fun vttTime(ms: Long): String {
        val h = ms / 3_600_000
        val m = ms / 60_000 % 60
        val s = ms / 1000 % 60
        return "%02d:%02d:%02d.%03d".format(h, m, s, ms % 1000)
    }
}
