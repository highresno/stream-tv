package no.highres.streamtv.playback

import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegSession
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.delay
import no.highres.streamtv.core.http.MediaServer
import no.highres.streamtv.core.http.Route
import no.highres.streamtv.core.stream.DeliveryMode
import no.highres.streamtv.core.stream.FfmpegArgs
import no.highres.streamtv.core.stream.HlsPlaylists
import no.highres.streamtv.core.stream.MediaInfo
import no.highres.streamtv.core.stream.StreamPlan
import no.highres.streamtv.core.subtitle.Cue
import no.highres.streamtv.core.subtitle.Subtitles
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Serves one video to the TV: either the file itself (DIRECT) or an HLS remux made by ffmpeg
 * starting at a keyframe. HLS time 0 is film time [offsetSec].
 */
class StreamSession(
    private val server: MediaServer,
    private val workRoot: File,
    private val videoPath: String,
    private val info: MediaInfo,
    val plan: StreamPlan,
) {
    val id = counter.incrementAndGet()
    private val prefix = "/s/$id/"
    private val dir = File(workRoot, id.toString())
    private var ffmpeg: FFmpegSession? = null

    var offsetSec = 0.0
        private set

    /** Stream time before which segments were deleted to save space. */
    @Volatile private var prunedUntilSec = 0.0

    /** Earliest film time the TV can still seek to without restarting the stream. */
    val earliestSec: Double get() = offsetSec + prunedUntilSec

    /** Path on the media server that the TV should open. */
    lateinit var urlPath: String
        private set

    val isHls: Boolean get() = plan.mode != DeliveryMode.DIRECT

    /** Film time up to which segments exist, and whether ffmpeg is done. */
    fun produced(): Pair<Double, Boolean> {
        if (!isHls) return info.durationSec to true
        val f = File(dir, FfmpegArgs.PLAYLIST)
        val state = HlsPlaylists.parseVideo(runCatching { f.readText() }.getOrDefault(""))
        return offsetSec + state.producedSec to state.complete
    }

    /**
     * Prepares the stream so that playback can start at film time [startSec]; returns the
     * position to ask the TV to start at (in the stream's own time). Suspends until ready.
     */
    suspend fun start(startSec: Double, cues: List<Cue>?, subtitleName: String?, subtitleLanguage: String?): Double {
        if (!isHls) {
            val ext = File(videoPath).extension.lowercase().ifEmpty { "mp4" }
            urlPath = "${prefix}video.$ext"
            server.put(urlPath, Route.FileRoute(File(videoPath), MediaServer.contentTypeFor("x.$ext")))
            return startSec
        }
        dir.deleteRecursively()
        dir.mkdirs()
        // Start a minute early so rewinding a little after "continue" works.
        val wanted = (startSec - 60).coerceAtLeast(0.0)
        offsetSec = MediaProbe.keyframeAtOrBefore(videoPath, wanted, info.startSec) ?: 0.0
        if (offsetSec > wanted + 1) offsetSec = 0.0

        val hasSubs = cues != null && subtitleName != null
        if (hasSubs) File(dir, HlsPlaylists.SUBS_VTT).writeText(Subtitles.toWebVtt(cues!!, (offsetSec * 1000).toLong()))
        val master = HlsPlaylists.master(if (hasSubs) subtitleName else null, subtitleLanguage)
        val remaining = (info.durationSec - offsetSec).coerceAtLeast(1.0)
        server.put("${prefix}${HlsPlaylists.MASTER}", Route.TextRoute(MediaServer.contentTypeFor("x.m3u8")) { master })
        server.put("${prefix}${FfmpegArgs.PLAYLIST}", Route.TextRoute(MediaServer.contentTypeFor("x.m3u8")) {
            runCatching { File(dir, FfmpegArgs.PLAYLIST).readText() }.getOrNull()
        })
        if (hasSubs) {
            server.put("${prefix}${HlsPlaylists.SUBS}", Route.TextRoute(MediaServer.contentTypeFor("x.m3u8")) { HlsPlaylists.subtitles(remaining) })
            server.put("${prefix}${HlsPlaylists.SUBS_VTT}", Route.FileRoute(File(dir, HlsPlaylists.SUBS_VTT), MediaServer.contentTypeFor("x.vtt")))
        }
        server.put(prefix, Route.FolderRoute(dir) { MediaServer.contentTypeFor(it) })
        urlPath = "${prefix}${HlsPlaylists.MASTER}"

        val args = FfmpegArgs.remux(videoPath, dir.path, offsetSec, plan)
        ffmpeg = FFmpegKit.executeWithArgumentsAsync(args.toTypedArray()) { }

        // Wait until two segments past the start point exist (or the end), so the TV neither
        // stalls at once nor gets clamped to the end of a playlist that is still too short.
        val startAt = (startSec - offsetSec).coerceAtLeast(0.0)
        val deadline = System.currentTimeMillis() + 60_000
        while (true) {
            val s = ffmpeg!!
            val state = HlsPlaylists.parseVideo(runCatching { File(dir, FfmpegArgs.PLAYLIST).readText() }.getOrDefault(""))
            if ((state.segments >= 2 && state.producedSec >= startAt + 12) || state.complete) break
            val rc = s.returnCode
            if (rc != null && !ReturnCode.isSuccess(rc)) error("ffmpeg: ${s.failStackTrace ?: s.allLogsAsString.takeLast(300)}")
            if (System.currentTimeMillis() > deadline) error("timeout preparing stream")
            delay(250)
        }
        return startAt
    }

    /** Frees disk space by deleting segments well behind [streamPosSec] when storage runs low. */
    fun pruneIfLow(streamPosSec: Double) {
        if (!isHls || dir.usableSpace > 1_500L * 1024 * 1024) return
        val text = runCatching { File(dir, FfmpegArgs.PLAYLIST).readText() }.getOrNull() ?: return
        var t = 0.0
        var dur = 0.0
        text.lineSequence().forEach { line ->
            when {
                line.startsWith("#EXTINF:") -> dur = line.removePrefix("#EXTINF:").substringBefore(',').toDoubleOrNull() ?: 0.0
                line.endsWith(".m4s") -> {
                    t += dur
                    if (t < streamPosSec - 120) {
                        File(dir, line.trim()).delete()
                        if (t > prunedUntilSec) prunedUntilSec = t
                    }
                }
            }
        }
    }

    /** Safe to call more than once and from any thread. */
    fun close() {
        runCatching { ffmpeg?.let { FFmpegKit.cancel(it.sessionId) } }
        server.removeAll(prefix)
        runCatching { dir.deleteRecursively() }
    }

    companion object {
        private val counter = AtomicInteger(0)
    }
}
