package no.highres.streamtv.core.library

/** What a video file name says about its content. */
data class MediaName(
    val title: String,
    val year: Int? = null,
    val season: Int? = null,
    val episode: Int? = null,
) {
    val isEpisode: Boolean get() = season != null && episode != null

    companion object {
        private val episodeRes = listOf(
            Regex("""(?i)^(.*?)[ ._\-\[(]*s(\d{1,2})[ ._\-]*e(\d{1,3})"""),
            Regex("""(?i)^(.*?)[ ._\-\[(]+(\d{1,2})x(\d{2,3})(?!\d)"""),
            Regex("""(?i)^(.*?)[ ._\-]*(?:season|sesong)[ ._\-]*(\d{1,2})[ ._\-]*(?:episode|episode|ep|del)[ ._\-]*(\d{1,3})"""),
        )
        private val yearRe = Regex("""(?<![0-9])(19[2-9]\d|20[0-4]\d)(?![0-9])""")
        private val junkRe = Regex(
            """(?i)(?<![a-z])(2160p|1080p|1080i|720p|576p|480p|4k|uhd|hdr10?\+?|dv|dolby[ .]?vision|bluray|blu-ray|brrip|bdrip|remux|web-?dl|web-?rip|webrip|hdtv|dvdrip|x26[45]|h\.?26[45]|hevc|avc|xvid|divx|aac\d?(\.\d)?|ac3|e-?ac-?3|dd[p+]?\d?(\.\d)?|dts(-hd)?|truehd|atmos|10bit|8bit|proper|repack|extended|unrated|imax|norsub|nordic|multi)(?![a-z])""",
        )

        fun parse(fileName: String): MediaName {
            val base = fileName.substringBeforeLast('.').let { if (it.isEmpty()) fileName else it }
            for (re in episodeRes) {
                val m = re.find(base) ?: continue
                val title = clean(m.groupValues[1])
                if (title.isEmpty()) continue
                val yearMatch = yearRe.find(title)
                val t = if (yearMatch != null && yearMatch.range.first > 0) clean(title.substring(0, yearMatch.range.first)) else title
                return MediaName(t, yearMatch?.value?.toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
            }
            // Movie: title ends at the last plausible year (not at the very start), or at the first junk token.
            val years = yearRe.findAll(base).filter { it.range.first > 0 }.toList()
            val year = years.lastOrNull()
            var cut = year?.range?.first ?: base.length
            junkRe.find(base)?.let { if (it.range.first in 1 until cut) cut = it.range.first }
            val title = clean(base.substring(0, cut))
            return MediaName(title.ifEmpty { clean(base) }, year?.value?.toInt())
        }

        private fun clean(s: String): String =
            s.replace(Regex("""[._]"""), " ")
                .replace(Regex("""\[[^\]]*\]"""), " ")
                .replace(Regex("""[(\[{]\s*$"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim(' ', '-', '(', '[')
                .trim()
    }
}
