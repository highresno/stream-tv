package no.highres.streamtv.core.stream

/** What ffprobe found in a video file. Indexes are absolute stream indexes in the file. */
data class MediaInfo(
    val container: String,
    val durationSec: Double,
    val video: VideoStream?,
    val audio: List<AudioStream>,
    val subtitles: List<SubtitleStream>,
    /** The file's first timestamp. ffprobe reports absolute times; ffmpeg's -ss is relative to this. */
    val startSec: Double = 0.0,
)

data class VideoStream(val index: Int, val codec: String, val width: Int, val height: Int, val tenBit: Boolean, val tag: String = "")
data class AudioStream(val index: Int, val codec: String, val channels: Int, val language: String?, val isDefault: Boolean)
data class SubtitleStream(val index: Int, val codec: String, val language: String?, val title: String?, val isDefault: Boolean, val isForced: Boolean) {
    val isText: Boolean get() = codec in TEXT_CODECS
    companion object {
        val TEXT_CODECS = setOf("subrip", "srt", "ass", "ssa", "webvtt", "mov_text", "text")
    }
}
