package no.highres.streamtv.core.link

import java.net.URI
import java.net.URLDecoder

enum class LinkType { FILE, HLS, DASH }

/** A video address pasted or shared into the app. */
data class VideoLink(val url: String, val type: LinkType, val title: String) {
    /** Apple TV plays HLS and MP4-family files itself; MKV, WebM and DASH it can't. */
    val tvCanPlay: Boolean
        get() = type == LinkType.HLS || (type == LinkType.FILE && extension in setOf("mp4", "m4v", "mov"))

    val extension: String get() = runCatching { URI(url).path.substringAfterLast('/').substringAfterLast('.', "").lowercase() }.getOrDefault("")
}

object Links {
    private val urlRe = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /** The first http(s) address in [text] (a shared text may hold a title and a link), or null. */
    fun parse(text: String): VideoLink? {
        val raw = urlRe.find(text)?.value?.trimEnd('.', ',', ')', ']') ?: return null
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        if (uri.host.isNullOrBlank()) return null
        val path = uri.path.orEmpty()
        val ext = path.substringAfterLast('/').substringAfterLast('.', "").lowercase()
        val type = when {
            ext == "m3u8" || path.contains(".m3u8") -> LinkType.HLS
            ext == "mpd" -> LinkType.DASH
            else -> LinkType.FILE
        }
        return VideoLink(raw, type, titleOf(uri))
    }

    /** File name without extension, made readable; else the host name. */
    private fun titleOf(uri: URI): String {
        val last = uri.path.orEmpty().trimEnd('/').substringAfterLast('/')
        val name = runCatching { URLDecoder.decode(last, "UTF-8") }.getOrDefault(last).substringBeforeLast('.')
        val generic = name.isBlank() || name.lowercase() in setOf("index", "master", "playlist", "manifest", "video", "stream")
        return if (generic) uri.host.removePrefix("www.") else name.replace('.', ' ').replace('_', ' ').trim()
    }
}
