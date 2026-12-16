package no.highres.streamtv.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import no.highres.streamtv.core.library.MediaName
import no.highres.streamtv.core.subtitle.OnlineSubtitle
import no.highres.streamtv.data.Episode
import no.highres.streamtv.data.Movie
import no.highres.streamtv.data.OnlineSubtitleException
import no.highres.streamtv.data.OnlineSubtitleFiles
import no.highres.streamtv.data.OpenSubtitlesClient
import no.highres.streamtv.data.Playable
import no.highres.streamtv.data.isLink
import no.highres.streamtv.playback.SubtitleTrack
import java.io.File

/** What a "Find online" search is for: the key downloads are kept under, and what to search by. */
data class FindTarget(val videoKey: String, val title: String, val year: Int?, val season: Int?, val episode: Int?, val localPath: String?) {
    companion object {
        fun of(item: Playable) = when (item) {
            is Movie -> FindTarget(item.id, item.title, item.year, null, null, item.file.path.takeUnless { item.isLink })
            is Episode -> FindTarget(item.id, item.show.displayTitle, null, item.season, item.number, item.file.path)
        }

        /** A file opened from another app or a link: search by its name. */
        fun ofName(key: String, name: String, localPath: String?): FindTarget {
            val n = MediaName.parse(name)
            return FindTarget(key, n.title, n.year, n.season, n.episode, localPath)
        }
    }
}

enum class FindProblem { NO_KEY, NETWORK, BAD_LOGIN, QUOTA }

data class FindState(
    val target: FindTarget,
    val searching: Boolean = true,
    val results: List<OnlineSubtitle> = emptyList(),
    val problem: FindProblem? = null,
    /** The result waiting for a sign-in before it can be downloaded. */
    val needsSignIn: OnlineSubtitle? = null,
    val signingIn: Boolean = false,
    val downloadingId: Long? = null,
    val quotaReset: String? = null,
)

/** State and work behind the "Find online" sheet. [onDownloaded] hands the new subtitle to whoever asked. */
class SubtitleFinder(
    private val scope: CoroutineScope,
    private val client: OpenSubtitlesClient,
    private val files: OnlineSubtitleFiles,
    private val onDownloaded: (FindTarget, SubtitleTrack, Int?) -> Unit,
) {
    private val _state = MutableStateFlow<FindState?>(null)
    val state: StateFlow<FindState?> = _state
    private var job: Job? = null

    val signedInAs: String? get() = client.username

    fun open(target: FindTarget) {
        _state.value = FindState(target)
        if (!client.hasKey) { _state.value = FindState(target, searching = false, problem = FindProblem.NO_KEY); return }
        job?.cancel()
        job = scope.launch {
            val hash = target.localPath?.let { withContext(Dispatchers.IO) { OpenSubtitlesClient.hashOf(it) } }
            val result = runCatching { client.search(hash, target.title, target.year, target.season, target.episode) }
            if (_state.value?.target != target) return@launch
            _state.value = result.fold(
                { FindState(target, searching = false, results = it) },
                { FindState(target, searching = false, problem = problemOf(it)) },
            )
        }
    }

    fun close() { job?.cancel(); _state.value = null }

    fun download(sub: OnlineSubtitle) {
        val st = _state.value ?: return
        if (st.downloadingId != null) return
        if (!client.signedIn) { _state.value = st.copy(needsSignIn = sub); return }
        _state.value = st.copy(downloadingId = sub.fileId, problem = null)
        job = scope.launch {
            val dir: File = files.dirFor(st.target.videoKey)
            runCatching { client.download(sub, dir, files.nameFor(sub)) }
                .onSuccess { r ->
                    _state.value = null
                    onDownloaded(st.target, SubtitleTrack.Downloaded(r.file.path, sub.language, sub.release), r.remaining)
                }
                .onFailure { e ->
                    val reset = (e as? OnlineSubtitleException)?.takeIf { it.reason == OnlineSubtitleException.Reason.QUOTA }?.detail
                    val problem = problemOf(e)
                    // A saved password that stopped working: ask again instead of failing quietly.
                    val again = if (problem == FindProblem.BAD_LOGIN) sub else null
                    _state.value = _state.value?.copy(downloadingId = null, problem = problem, quotaReset = reset, needsSignIn = again)
                }
        }
    }

    fun signIn(user: String, password: String) {
        val st = _state.value ?: return
        _state.value = st.copy(signingIn = true, problem = null)
        scope.launch {
            runCatching { client.signIn(user, password) }
                .onSuccess {
                    val now = _state.value ?: return@onSuccess
                    _state.value = now.copy(signingIn = false, needsSignIn = null)
                    now.needsSignIn?.let { download(it) }
                }
                .onFailure { e -> _state.value = _state.value?.copy(signingIn = false, problem = problemOf(e)) }
        }
    }

    fun cancelSignIn() { _state.value = _state.value?.copy(needsSignIn = null, problem = null) }

    fun signOut() { client.signOut() }

    private fun problemOf(e: Throwable): FindProblem = when ((e as? OnlineSubtitleException)?.reason) {
        OnlineSubtitleException.Reason.NO_KEY -> FindProblem.NO_KEY
        OnlineSubtitleException.Reason.BAD_LOGIN, OnlineSubtitleException.Reason.NOT_SIGNED_IN -> FindProblem.BAD_LOGIN
        OnlineSubtitleException.Reason.QUOTA -> FindProblem.QUOTA
        else -> FindProblem.NETWORK
    }
}
