package no.highres.streamtv.playback

import no.highres.streamtv.core.library.SubtitleFiles
import java.util.Locale

/** English name for a language code ("no", "nor", "en", "eng" …), or null when unknown. */
fun languageName(code: String?): String? {
    val c = code?.let { SubtitleFiles.normalizeLanguage(it) ?: it }?.lowercase() ?: return null
    if (c == "und") return null
    return when (c) {
        "no", "nb", "nn" -> "Norwegian"
        "en" -> "English"
        "sv" -> "Swedish"
        "da" -> "Danish"
        else -> Locale.forLanguageTag(c).getDisplayLanguage(Locale.ENGLISH).takeIf { it.isNotBlank() && it != c }?.replaceFirstChar { it.uppercase() }
    }
}

/** Menu label for a subtitle downloaded from OpenSubtitles: language and release name. */
fun downloadedLabel(context: android.content.Context, track: SubtitleTrack.Downloaded): String =
    listOfNotNull(languageName(track.language), track.release.takeIf { it.isNotBlank() }).joinToString(" · ")
        .ifEmpty { context.getString(no.highres.streamtv.R.string.subtitle_downloaded) }
