package no.highres.streamtv.data

import no.highres.streamtv.core.library.MediaName
import no.highres.streamtv.core.library.SubtitleFile

/** One video file on the phone. */
data class VideoFile(
    val path: String,
    val fileName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val name: MediaName,
    val subtitleFiles: List<SubtitleFile>,
)

/** Poster and text from TMDB; null fields when unknown. */
@kotlinx.serialization.Serializable
data class Artwork(
    val tmdbId: Int,
    val title: String,
    val year: Int? = null,
    val overview: String? = null,
    val genre: String? = null,
    val posterPath: String? = null,
    val backdropPath: String? = null,
) {
    val posterUrl: String? get() = posterPath?.let { "https://image.tmdb.org/t/p/w342$it" }
    val backdropUrl: String? get() = backdropPath?.let { "https://image.tmdb.org/t/p/w780$it" }
}

/** Anything that can be played: a movie or an episode. */
sealed interface Playable {
    val file: VideoFile
    val id: String get() = file.path
}

/** A web link played like a movie; its address is the path and the key for its position. */
val Playable.isLink: Boolean get() = file.path.startsWith("http://") || file.path.startsWith("https://")

fun no.highres.streamtv.core.link.VideoLink.asPlayable(): Movie =
    Movie(VideoFile(url, title, 0, 0, MediaName(title), emptyList()), null)

data class Movie(override val file: VideoFile, val artwork: Artwork?) : Playable {
    val title: String get() = artwork?.title ?: file.name.title
    val year: Int? get() = artwork?.year ?: file.name.year
}

data class Episode(override val file: VideoFile, val show: Show, val season: Int, val number: Int, val episodeTitle: String?) : Playable {
    override fun equals(other: Any?) = other is Episode && other.file.path == file.path
    override fun hashCode() = file.path.hashCode()
}

class Show(val key: String, val title: String, val year: Int?, val artwork: Artwork?) {
    var episodes: List<Episode> = emptyList()
        internal set
    val seasons: List<Int> get() = episodes.map { it.season }.distinct().sorted()
    val displayTitle: String get() = artwork?.title ?: title
    fun episodesIn(season: Int) = episodes.filter { it.season == season }.sortedBy { it.number }
}

data class Library(
    val movies: List<Movie> = emptyList(),
    val shows: List<Show> = emptyList(),
    val loading: Boolean = true,
) {
    fun find(path: String): Playable? = movies.firstOrNull { it.file.path == path }
        ?: shows.asSequence().flatMap { it.episodes }.firstOrNull { it.file.path == path }
}
