package no.highres.streamtv.core.stream

import java.util.Locale

object HlsPlaylists {
    const val MASTER = "master.m3u8"
    const val SUBS = "subs.m3u8"
    const val SUBS_VTT = "subs.vtt"

    /** Master playlist; with [subtitleName] it adds one default WebVTT rendition. */
    fun master(subtitleName: String?, subtitleLanguage: String?): String {
        val sb = StringBuilder("#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-INDEPENDENT-SEGMENTS\n")
        if (subtitleName != null) {
            sb.append("#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID=\"subs\",NAME=\"").append(subtitleName.replace("\"", ""))
                .append("\",")
            if (subtitleLanguage != null) sb.append("LANGUAGE=\"").append(subtitleLanguage).append("\",")
            sb.append("DEFAULT=YES,AUTOSELECT=YES,FORCED=NO,URI=\"").append(SUBS).append("\"\n")
            sb.append("#EXT-X-STREAM-INF:BANDWIDTH=40000000,SUBTITLES=\"subs\"\n")
        } else {
            sb.append("#EXT-X-STREAM-INF:BANDWIDTH=40000000\n")
        }
        sb.append(FfmpegArgs.PLAYLIST).append('\n')
        return sb.toString()
    }

    /** One WebVTT segment spanning the whole film. */
    fun subtitles(durationSec: Double): String {
        val d = String.format(Locale.US, "%.3f", durationSec)
        val target = kotlin.math.ceil(durationSec).toLong().coerceAtLeast(1)
        return "#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-TARGETDURATION:$target\n#EXT-X-MEDIA-SEQUENCE:0\n" +
            "#EXT-X-PLAYLIST-TYPE:VOD\n#EXTINF:$d,\n$SUBS_VTT\n#EXT-X-ENDLIST\n"
    }

    data class VideoPlaylistState(val segments: Int, val producedSec: Double, val complete: Boolean)

    fun parseVideo(text: String): VideoPlaylistState {
        var n = 0
        var total = 0.0
        text.lineSequence().forEach { line ->
            if (line.startsWith("#EXTINF:")) {
                n++
                total += line.removePrefix("#EXTINF:").substringBefore(',').toDoubleOrNull() ?: 0.0
            }
        }
        return VideoPlaylistState(n, total, text.contains("#EXT-X-ENDLIST"))
    }
}
