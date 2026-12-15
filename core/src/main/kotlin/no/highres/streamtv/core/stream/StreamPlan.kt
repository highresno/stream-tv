package no.highres.streamtv.core.stream

/** How a file reaches the TV without re-encoding the picture. */
enum class DeliveryMode { DIRECT, REMUX, REMUX_AUDIO, UNSUPPORTED }

enum class AudioAction { COPY, TO_AAC, TO_AC3 }

data class StreamPlan(
    val mode: DeliveryMode,
    val videoIndex: Int,
    val audioIndex: Int?,
    val audioAction: AudioAction,
    val isHevc: Boolean,
) {
    companion object {
        private val okVideo = setOf("h264", "hevc")
        private val copyAudio = setOf("aac", "ac3", "eac3")
        private val directContainers = setOf("mov", "mp4", "m4a", "3gp", "3g2", "mj2")

        /** [needsSubtitles] forces HLS, since a plain file URL cannot carry a subtitle track. */
        fun choose(info: MediaInfo, needsSubtitles: Boolean): StreamPlan {
            val v = info.video ?: return StreamPlan(DeliveryMode.UNSUPPORTED, -1, null, AudioAction.COPY, false)
            if (v.codec !in okVideo) return StreamPlan(DeliveryMode.UNSUPPORTED, v.index, null, AudioAction.COPY, false)
            val audio = info.audio.firstOrNull { it.isDefault } ?: info.audio.firstOrNull()
            val action = when {
                audio == null || audio.codec in copyAudio -> AudioAction.COPY
                audio.channels > 2 -> AudioAction.TO_AC3
                else -> AudioAction.TO_AAC
            }
            val hevc = v.codec == "hevc"
            val containerOk = info.container.split(',').any { it in directContainers }
            val mode = when {
                action != AudioAction.COPY -> DeliveryMode.REMUX_AUDIO
                // Apple TV only plays HEVC tagged hvc1; remuxing retags hev1 files.
                containerOk && !needsSubtitles && (!hevc || v.tag == "hvc1") -> DeliveryMode.DIRECT
                else -> DeliveryMode.REMUX
            }
            return StreamPlan(mode, v.index, audio?.index, action, hevc)
        }
    }
}
