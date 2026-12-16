package no.highres.streamtv.core.library

/** A subtitle file next to a video, e.g. "Film.2019.no.srt" for "Film.2019.mkv". */
data class SubtitleFile(val path: String, val fileName: String, val language: String?)

object SubtitleFiles {
    val extensions = setOf("srt", "vtt")

    private val languageCodes = mapOf(
        "no" to "no", "nb" to "no", "nn" to "no", "nor" to "no", "nob" to "no", "norsk" to "no", "norwegian" to "no",
        "en" to "en", "eng" to "en", "english" to "en", "engelsk" to "en",
        "sv" to "sv", "swe" to "sv", "swedish" to "sv", "svenska" to "sv", "svensk" to "sv",
        "da" to "da", "dan" to "da", "danish" to "da", "dansk" to "da",
        "fi" to "fi", "fin" to "fi", "finnish" to "fi",
        "de" to "de", "ger" to "de", "deu" to "de", "german" to "de",
        "fr" to "fr", "fre" to "fr", "fra" to "fr", "french" to "fr",
        "es" to "es", "spa" to "es", "spanish" to "es",
    )

    /** Normalizes a language tag like "nor", "Norwegian" or "en-US" to a two-letter code, or null. */
    fun normalizeLanguage(tag: String?): String? {
        if (tag.isNullOrBlank()) return null
        val t = tag.lowercase().substringBefore('-').substringBefore('_')
        return languageCodes[t]
    }

    /** Picks subtitle files in [siblings] that belong to [videoFileName], best first (Norwegian, then English). */
    fun match(videoFileName: String, siblings: List<Pair<String, String>>): List<SubtitleFile> {
        val stem = videoFileName.substringBeforeLast('.').lowercase()
        return siblings.mapNotNull { (path, name) ->
            val ext = name.substringAfterLast('.', "").lowercase()
            if (ext !in extensions) return@mapNotNull null
            val subStem = name.substringBeforeLast('.').lowercase()
            if (subStem != stem && !subStem.startsWith("$stem.") && !subStem.startsWith("${stem}_") && !subStem.startsWith("$stem ")) return@mapNotNull null
            val tags = subStem.removePrefix(stem).split('.', '_', ' ', '-').filter { it.isNotBlank() }
            val lang = tags.firstNotNullOfOrNull { normalizeLanguage(it) }
            SubtitleFile(path, name, lang)
        }.sortedBy { rank(it.language) }
    }

    fun rank(language: String?): Int = when (language) { "no" -> 0; "en" -> 2; null -> 1; else -> 3 }
}
