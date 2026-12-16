package no.highres.streamtv.playback

import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import no.highres.streamtv.core.library.SubtitleFile
import no.highres.streamtv.core.stream.FfmpegArgs
import no.highres.streamtv.core.stream.SubtitleStream
import no.highres.streamtv.core.subtitle.Cue
import no.highres.streamtv.core.subtitle.Subtitles
import java.io.File

/** A subtitle the user can pick for a video. */
sealed interface SubtitleTrack {
    val key: String
    val language: String?

    /** A .srt or .vtt next to the video. */
    data class External(val file: SubtitleFile) : SubtitleTrack {
        override val key get() = "file:${file.path}"
        override val language get() = file.language
    }

    /** A text subtitle stream inside the video file. */
    data class Embedded(val stream: SubtitleStream) : SubtitleTrack {
        override val key get() = "stream:${stream.index}"
        override val language get() = no.highres.streamtv.core.library.SubtitleFiles.normalizeLanguage(stream.language)
    }

    /** A file the user picked with the system file picker, copied into app storage. */
    data class Picked(val path: String, val name: String) : SubtitleTrack {
        override val key get() = "picked:$path"
        override val language: String? get() = null
    }

    companion object {
        /** The key of an external or picked track inside a player's track id (which may carry a prefix), or null. */
        fun sideloadedKey(trackId: String?): String? {
            if (trackId == null) return null
            val at = listOf("file:", "picked:").map { trackId.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: return null
            return trackId.substring(at)
        }
    }
}

/** Turns any [SubtitleTrack] into cues. Embedded tracks are extracted once and cached. Blocking. */
class SubtitleLoader(private val cacheDir: File) {
    fun cues(videoPath: String, track: SubtitleTrack): List<Cue> = when (track) {
        is SubtitleTrack.External -> Subtitles.parse(Subtitles.decode(File(track.file.path).readBytes()))
        is SubtitleTrack.Picked -> Subtitles.parse(Subtitles.decode(File(track.path).readBytes()))
        is SubtitleTrack.Embedded -> Subtitles.parse(extract(videoPath, track.stream.index).readText())
    }

    private val locks = java.util.concurrent.ConcurrentHashMap<String, Any>()

    /** Extracts once per file and stream; a second caller waits for the first. */
    fun extract(videoPath: String, index: Int): File {
        val src = File(videoPath)
        val out = File(cacheDir, "subs-${(videoPath + src.length() + src.lastModified()).hashCode()}-$index.vtt")
        synchronized(locks.getOrPut(out.path) { Any() }) {
            if (out.isFile && out.length() > 0) return out
            cacheDir.mkdirs()
            val tmp = File.createTempFile("subs", ".vtt", cacheDir)
            try {
                val session = FFmpegKit.executeWithArguments(FfmpegArgs.extractSubtitle(videoPath, index, tmp.path).toTypedArray())
                if (!ReturnCode.isSuccess(session.returnCode) || tmp.length() == 0L) error("subtitle extraction failed")
                if (!tmp.renameTo(out)) error("could not save subtitles")
                return out
            } finally {
                tmp.delete()
            }
        }
    }
}
