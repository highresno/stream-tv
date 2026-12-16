package no.highres.streamtv.playback

import com.arthenica.ffmpegkit.FFprobeKit
import no.highres.streamtv.core.stream.AudioStream
import no.highres.streamtv.core.stream.FfmpegArgs
import no.highres.streamtv.core.stream.MediaInfo
import no.highres.streamtv.core.stream.SubtitleStream
import no.highres.streamtv.core.stream.VideoStream
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** Reads stream information with ffprobe (blocking). Results are cached per path and size. */
object MediaProbe {
    private val cache = ConcurrentHashMap<String, MediaInfo>()

    fun probe(path: String, size: Long): MediaInfo? {
        val key = "$path|$size"
        cache[key]?.let { return it }
        val session = FFprobeKit.getMediaInformation(path)
        val mi = session.mediaInformation ?: return null
        var video: VideoStream? = null
        val audio = ArrayList<AudioStream>()
        val subs = ArrayList<SubtitleStream>()
        for (s in mi.streams) {
            val props: JSONObject = s.allProperties ?: JSONObject()
            val tags = props.optJSONObject("tags")
            val disp = props.optJSONObject("disposition")
            val index = s.index.toInt()
            val codec = (s.codec ?: "").lowercase()
            val lang = tags?.optString("language")?.takeIf { it.isNotBlank() && it != "und" }
            when (s.type) {
                "video" -> if (video == null && disp?.optInt("attached_pic") != 1) {
                    val pix = props.optString("pix_fmt")
                    val tag = props.optString("codec_tag_string").lowercase()
                    video = VideoStream(index, codec, s.width?.toInt() ?: 0, s.height?.toInt() ?: 0, pix.contains("10"), tag)
                }
                "audio" -> audio += AudioStream(index, codec, props.optInt("channels", 2), lang, disp?.optInt("default") == 1)
                "subtitle" -> subs += SubtitleStream(
                    index, codec, lang, tags?.optString("title")?.takeIf { it.isNotBlank() },
                    disp?.optInt("default") == 1, disp?.optInt("forced") == 1,
                )
            }
        }
        val start = mi.startTime?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: 0.0
        val info = MediaInfo(mi.format ?: "", mi.duration?.toDoubleOrNull() ?: 0.0, video, audio, subs, start)
        cache[key] = info
        return info
    }

    /**
     * The keyframe at or before film time [sec], or null. ffprobe works in absolute timestamps,
     * so the file's [startSec] is added before probing and taken off the answer.
     */
    fun keyframeAtOrBefore(path: String, sec: Double, startSec: Double): Double? {
        if (sec <= 0.0) return 0.0
        val session = FFprobeKit.executeWithArguments(FfmpegArgs.keyframeProbe(path, sec + startSec).toTypedArray())
        return FfmpegArgs.parseKeyframe(session.output ?: "")?.let { (it - startSec).coerceAtLeast(0.0) }
    }
}
