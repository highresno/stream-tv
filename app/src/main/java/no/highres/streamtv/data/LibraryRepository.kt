package no.highres.streamtv.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Scans the phone, groups episodes into shows and adds TMDB artwork in the background. */
class LibraryRepository(context: Context, private val tmdb: Tmdb, private val progress: WatchProgress) {
    private val scanner = MediaScanner(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _library = MutableStateFlow(Library())
    val library: StateFlow<Library> = _library
    private var job: Job? = null

    fun refresh() {
        if (job?.isActive == true) return
        job = scope.launch {
            _library.value = _library.value.copy(loading = true)
            val files = scanner.scan()
            _library.value = build(files, withArtwork = false)
            if (tmdb.enabled) _library.value = build(files, withArtwork = true)
        }
    }

    private fun showKey(title: String) = title.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    private fun build(files: List<VideoFile>, withArtwork: Boolean): Library {
        val movies = files.filter { !it.name.isEpisode }.map { f ->
            Movie(f, if (withArtwork) tmdb.lookup(f.name.title, f.name.year, tv = false) else null)
        }.sortedBy { it.title.lowercase() }

        val shows = files.filter { it.name.isEpisode }.groupBy { showKey(it.name.title) }.map { (key, eps) ->
            val first = eps.first().name
            val art = if (withArtwork) tmdb.lookup(first.title, first.year, tv = true) else null
            val show = Show(key, first.title, first.year, art)
            show.episodes = eps.map { f ->
                val names = if (art != null) tmdb.episodeNames(art.tmdbId, f.name.season!!) else emptyMap()
                Episode(f, show, f.name.season!!, f.name.episode!!, names[f.name.episode!!])
            }.sortedWith(compareBy({ it.season }, { it.number }))
            show
        }.sortedBy { it.displayTitle.lowercase() }
        return Library(movies, shows, loading = false)
    }

    /** The episode after [episode] in the same show, across seasons, or null at the end. */
    fun episodeAfter(episode: Episode): Episode? {
        val eps = episode.show.episodes
        return eps.getOrNull(eps.indexOf(episode) + 1)
    }

    /** The episode to continue: the last one watched if unfinished, else the one after it. */
    fun nextEpisode(show: Show): Episode? {
        val eps = show.episodes
        val p = progress.all.value
        val lastIdx = eps.indices.filter { p[eps[it].file.path] != null }.maxByOrNull { p[eps[it].file.path]!!.updatedAt }
            ?: return eps.firstOrNull()
        val last = eps[lastIdx]
        if (p[last.file.path]?.finished != true) return last
        return eps.getOrNull(lastIdx + 1) ?: eps.firstOrNull { p[it.file.path]?.finished != true }
    }
}
