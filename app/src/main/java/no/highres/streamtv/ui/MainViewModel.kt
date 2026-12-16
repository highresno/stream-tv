package no.highres.streamtv.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import no.highres.streamtv.R
import no.highres.streamtv.StreamTvApp
import no.highres.streamtv.core.airplay.AirPlayException
import no.highres.streamtv.core.airplay.AirPlayReceiver
import no.highres.streamtv.core.stream.DeliveryMode
import no.highres.streamtv.data.Episode
import no.highres.streamtv.data.Playable
import no.highres.streamtv.data.Show
import no.highres.streamtv.playback.FileDescription
import no.highres.streamtv.playback.SubtitleTrack
import no.highres.streamtv.tv.TvPairing
import java.io.File

sealed interface Screen {
    data object Library : Screen
    data class Series(val showKey: String) : Screen
}

/** Film sheet: description loads after opening. [subtitleKey] null means subtitles off. */
data class FilmSheet(
    val item: Playable,
    val description: FileDescription? = null,
    val extraTracks: List<SubtitleTrack> = emptyList(),
    val subtitleKey: String? = null,
    val userChoseSubtitle: Boolean = false,
) {
    val tracks: List<SubtitleTrack> get() = (description?.subtitles ?: emptyList()) + extraTracks
    val selected: SubtitleTrack? get() = tracks.firstOrNull { it.key == subtitleKey }
}

enum class PairPhase { REQUESTING, ENTERING, CHECKING, DONE, FAILED }

data class PairState(val tv: AirPlayReceiver, val pin: String = "", val phase: PairPhase = PairPhase.REQUESTING, val message: String? = null)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app as StreamTvApp
    val library = graph.library.library
    val progress = graph.progress.all
    val tvs = graph.discovery.tvs
    val nowPlaying = graph.playback.state
    val updater = graph.updater

    private val _screen = MutableStateFlow<Screen>(Screen.Library)
    val screen: StateFlow<Screen> = _screen
    private val _film = MutableStateFlow<FilmSheet?>(null)
    val film: StateFlow<FilmSheet?> = _film
    private val _tvSheet = MutableStateFlow(false)
    val tvSheet: StateFlow<Boolean> = _tvSheet
    private val _pair = MutableStateFlow<PairState?>(null)
    val pair: StateFlow<PairState?> = _pair
    private val _playerOpen = MutableStateFlow(false)
    val playerOpen: StateFlow<Boolean> = _playerOpen
    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast
    private val _selectedTvId = MutableStateFlow(graph.settings.selectedTvId)
    val selectedTvId: StateFlow<String?> = _selectedTvId
    val selectedTvName: String? get() = graph.settings.selectedTvName

    private var pendingPlay = false
    private var pairing: TvPairing? = null
    private var toastJob: Job? = null

    init {
        viewModelScope.launch { graph.playback.messages.collect { say(it) } }
        viewModelScope.launch {
            var wasPlaying = false
            nowPlaying.collect { np -> if (np == null && wasPlaying) _playerOpen.value = false; wasPlaying = np != null }
        }
    }

    fun say(text: String) {
        _toast.value = text
        toastJob?.cancel()
        toastJob = viewModelScope.launch { delay(2600); _toast.value = null }
    }

    private fun str(id: Int, vararg a: Any) = getApplication<Application>().getString(id, *a)

    fun refreshLibrary() = graph.library.refresh()
    fun startDiscovery() = graph.discovery.acquire()
    fun stopDiscovery() = graph.discovery.release()

    fun selectedTv(): AirPlayReceiver? = tvs.value.firstOrNull { it.id == _selectedTvId.value }
    fun isPaired(tv: AirPlayReceiver) = graph.settings.credentials(tv.id) != null

    // Navigation
    fun openSeries(show: Show) { _screen.value = Screen.Series(show.key) }
    fun goLibrary() { _screen.value = Screen.Library }
    fun openPlayer() { _playerOpen.value = true }
    fun closePlayer() { _playerOpen.value = false }
    fun nextEpisode(show: Show): Episode? = graph.library.nextEpisode(show)

    // Film sheet
    fun openFilm(item: Playable) {
        _film.value = FilmSheet(item)
        viewModelScope.launch {
            val d = graph.playback.describe(item.file)
            val cur = _film.value ?: return@launch
            if (cur.item.id != item.id) return@launch
            // Default: best text subtitle (Norwegian first); the user can turn it off.
            val best = d.subtitles.sortedBy { no.highres.streamtv.core.library.SubtitleFiles.rank(it.language) }.firstOrNull()
            _film.value = cur.copy(description = d, subtitleKey = if (cur.userChoseSubtitle) cur.subtitleKey else best?.key)
            graph.playback.warmUp(item.file, _film.value?.selected)
        }
    }

    fun closeFilm() { _film.value = null }

    fun chooseSubtitle(key: String?) {
        val f = _film.value ?: return
        _film.value = f.copy(subtitleKey = key, userChoseSubtitle = true)
        graph.playback.warmUp(f.item.file, _film.value?.selected)
    }

    /** Copies a picked .srt into app storage and selects it. */
    fun addPickedSubtitle(uri: Uri) {
        val f = _film.value ?: return
        viewModelScope.launch {
            val track = withContext(Dispatchers.IO) {
                runCatching {
                    val cr = getApplication<Application>().contentResolver
                    val name = cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    } ?: "undertekst.srt"
                    val dir = File(getApplication<Application>().filesDir, "picked-subtitles").apply { mkdirs() }
                    val out = File(dir, "${System.currentTimeMillis()}-$name")
                    cr.openInputStream(uri)!!.use { input -> out.outputStream().use { input.copyTo(it) } }
                    SubtitleTrack.Picked(out.path, name)
                }.getOrNull()
            }
            if (track == null) { say(str(R.string.toast_subtitle_failed)); return@launch }
            val cur = _film.value ?: return@launch
            _film.value = cur.copy(extraTracks = cur.extraTracks + track, subtitleKey = track.key, userChoseSubtitle = true)
        }
    }

    fun resumePosition(item: Playable): Double = graph.progress[item.id]?.takeIf { it.isStarted }?.positionSec ?: 0.0

    fun play(fromStart: Boolean = false) {
        val f = _film.value ?: return
        val d = f.description
        if (d?.plan?.mode == DeliveryMode.UNSUPPORTED || d?.info?.video == null && d != null) { say(str(R.string.toast_unsupported)); return }
        val tv = selectedTv()
        if (tv == null || !isPaired(tv)) {
            pendingPlay = true
            _tvSheet.value = true
            if (tv != null) startPairing(tv)
            return
        }
        val start = if (fromStart) 0.0 else resumePosition(f.item)
        graph.playback.play(f.item, tv, f.selected, f.tracks, start)
        _film.value = null
        _playerOpen.value = true
    }

    // TV picker and pairing
    fun openTvSheet() { pendingPlay = false; _tvSheet.value = true }
    fun closeTvSheet() { _tvSheet.value = false; pendingPlay = false; cancelPairing() }

    fun pickTv(tv: AirPlayReceiver) {
        if (!isPaired(tv)) { startPairing(tv); return }
        chooseTv(tv)
    }

    private fun chooseTv(tv: AirPlayReceiver) {
        graph.settings.selectedTvId = tv.id
        graph.settings.selectedTvName = tv.name
        _selectedTvId.value = tv.id
        _tvSheet.value = false
        _pair.value = null
        if (pendingPlay) { pendingPlay = false; play() } else say(str(R.string.toast_connected, tv.name))
    }

    private fun startPairing(tv: AirPlayReceiver) {
        pairing?.close()
        val p = TvPairing(tv)
        pairing = p
        _pair.value = PairState(tv)
        viewModelScope.launch {
            runCatching { p.begin() }
                .onSuccess { if (pairing === p) _pair.value = PairState(tv, phase = PairPhase.ENTERING) }
                .onFailure { if (pairing === p) _pair.value = PairState(tv, phase = PairPhase.FAILED, message = str(R.string.pair_failed, tv.name)) }
        }
    }

    fun retryPairing() { _pair.value?.tv?.let { startPairing(it) } }

    fun cancelPairing() { pairing?.close(); pairing = null; _pair.value = null }

    fun pinKey(key: String) {
        val st = _pair.value ?: return
        if (st.phase != PairPhase.ENTERING) return
        if (key == "del") { _pair.value = st.copy(pin = st.pin.dropLast(1), message = null); return }
        if (st.pin.length >= 4) return
        val pin = st.pin + key
        _pair.value = st.copy(pin = pin, message = null)
        if (pin.length == 4) submitPin(st.tv, pin)
    }

    private fun submitPin(tv: AirPlayReceiver, pin: String) {
        val p = pairing ?: return
        _pair.value = _pair.value?.copy(phase = PairPhase.CHECKING)
        viewModelScope.launch {
            try {
                val creds = p.finish(pin)
                graph.settings.saveCredentials(tv.id, creds)
                _pair.value = _pair.value?.copy(phase = PairPhase.DONE)
                delay(700)
                chooseTv(tv)
            } catch (e: AirPlayException) {
                if (e.reason == AirPlayException.Reason.WRONG_PIN) {
                    say(str(R.string.pair_wrong))
                    startPairing(tv)
                } else {
                    _pair.value = PairState(tv, phase = PairPhase.FAILED, message = str(R.string.pair_failed, tv.name))
                }
            } catch (e: Exception) {
                _pair.value = PairState(tv, phase = PairPhase.FAILED, message = str(R.string.pair_failed, tv.name))
            }
        }
    }

    // Remote
    fun togglePlay() = graph.playback.togglePlay()
    fun skip(sec: Double) = graph.playback.skip(sec)
    fun seekTo(sec: Double) = graph.playback.seekTo(sec)
    fun cycleSubtitle() = graph.playback.cycleSubtitle()
    fun stop() = graph.playback.stop()
    fun subtitleLabel(track: SubtitleTrack) = graph.playback.subtitleLabel(track)

    override fun onCleared() {
        pairing?.close()
        super.onCleared()
    }
}
