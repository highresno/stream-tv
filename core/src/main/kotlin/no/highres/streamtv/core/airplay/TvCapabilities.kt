package no.highres.streamtv.core.airplay

import no.highres.streamtv.core.stream.VideoStream

/** Why a TV can't show a video's picture, so we can say so before trying. */
enum class TvVideoProblem { HEVC, RESOLUTION, TEN_BIT_H264 }

/** What an Apple TV model can decode, by the model id in its mDNS TXT record. */
object TvCapabilities {
    /** Apple TV HD (AppleTV5,3) and older: H.264 up to 1080p, no HEVC. */
    fun isHdOnly(model: String): Boolean =
        model.startsWith("AppleTV5,") || model.startsWith("AppleTV3,") || model.startsWith("AppleTV2,")

    /** A friendly name for the models whose limits we know. */
    fun label(model: String): String? = when {
        model.startsWith("AppleTV5,") -> "Apple TV HD"
        model.startsWith("AppleTV3,") || model.startsWith("AppleTV2,") -> "an older Apple TV"
        else -> null
    }

    /** Null when [tv] should be able to show [video]; models we don't know are assumed able. */
    fun problem(tv: AirPlayReceiver, video: VideoStream): TvVideoProblem? = when {
        video.codec == "h264" && video.tenBit -> TvVideoProblem.TEN_BIT_H264
        !isHdOnly(tv.model) -> null
        video.codec == "hevc" -> TvVideoProblem.HEVC
        video.width > 1920 || video.height > 1088 -> TvVideoProblem.RESOLUTION
        else -> null
    }
}
