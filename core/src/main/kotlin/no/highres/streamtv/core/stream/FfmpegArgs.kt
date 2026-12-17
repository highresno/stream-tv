package no.highres.streamtv.core.stream

import java.util.Locale

/** Builds ffmpeg argument lists. Kept pure so they can be unit tested. */
object FfmpegArgs {
    const val PLAYLIST = "video.m3u8"
    const val INIT = "init.mp4"

    /**
     * ffprobe arguments that print the keyframe at or before [sec] as "pts,flags".
     * Remuxing must start exactly on a keyframe so the HLS timeline (which starts at 0)
     * maps to film time by a known offset; subtitles are shifted by that offset.
     */
    fun keyframeProbe(input: String, sec: Double): List<String> = listOf(
        "-v", "error", "-select_streams", "v:0", "-read_intervals", "${fmt(sec)}%+#1",
        "-show_entries", "packet=pts_time,flags", "-of", "csv=p=0", input,
    )

    fun parseKeyframe(output: String): Double? =
        output.lineSequence().firstNotNullOfOrNull { it.trim().substringBefore(',').toDoubleOrNull() }

    /** Remux to fMP4 HLS from keyframe [keyframeSec]; output time 0 is that keyframe. */
    fun remux(input: String, outDir: String, keyframeSec: Double, plan: StreamPlan): List<String> {
        val a = ArrayList<String>()
        a += listOf("-hide_banner", "-nostdin", "-y", "-loglevel", "warning")
        // ffmpeg seeks ~0.13 s before -ss when the video has B-frames; +0.2 s keeps it on this keyframe.
        if (keyframeSec > 0.0) a += listOf("-ss", fmt(keyframeSec + 0.2))
        // Stream copy is far faster than real time; throttle it so a whole UHD film is not
        // written to the phone at once. No -readrate_initial_burst: the bundled ffmpeg-kit
        // fftools reject it ("Unrecognized option"), although its libraries are newer.
        a += listOf("-readrate", "4")
        a += listOf("-i", input, "-map", "0:${plan.videoIndex}")
        plan.audioIndex?.let { a += listOf("-map", "0:$it") }
        a += listOf("-c:v", "copy")
        if (plan.isHevc) a += listOf("-tag:v", "hvc1")
        when (plan.audioAction) {
            AudioAction.COPY -> a += listOf("-c:a", "copy")
            AudioAction.TO_AAC -> a += listOf("-c:a", "aac", "-b:a", "192k", "-ac", "2")
            AudioAction.TO_AC3 -> a += listOf("-c:a", "ac3", "-b:a", "640k", "-ac", "6")
        }
        a += listOf(
            "-sn", "-dn",
            "-f", "hls",
            "-hls_segment_options", "use_editlist=0",
            "-hls_time", "6",
            "-hls_playlist_type", "event",
            "-hls_segment_type", "fmp4",
            "-hls_flags", "independent_segments+temp_file",
            "-hls_fmp4_init_filename", INIT,
            "-hls_segment_filename", "$outDir/seg%05d.m4s",
            "$outDir/$PLAYLIST",
        )
        return a
    }

    /** Extracts one embedded text subtitle stream to a WebVTT file. */
    fun extractSubtitle(input: String, streamIndex: Int, output: String): List<String> = listOf(
        "-hide_banner", "-nostdin", "-y", "-loglevel", "error",
        "-i", input, "-map", "0:$streamIndex", "-c:s", "webvtt", "-f", "webvtt", output,
    )

    private fun fmt(d: Double) = String.format(Locale.US, "%.3f", d)
}
