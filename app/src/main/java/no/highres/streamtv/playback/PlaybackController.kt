package no.highres.streamtv.playback

import android.content.ComponentName
import android.content.Context
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import no.highres.streamtv.R
import no.highres.streamtv.core.airplay.AirPlayException
import no.highres.streamtv.core.airplay.AirPlayPlayback
import no.highres.streamtv.core.airplay.AirPlayReceiver
import no.highres.streamtv.core.http.MediaServer
import no.highres.streamtv.core.stream.DeliveryMode
import no.highres.streamtv.core.stream.MediaInfo
import no.highres.streamtv.core.stream.StreamPlan
import no.highres.streamtv.data.Playable
import no.highres.streamtv.data.Settings
import no.highres.streamtv.data.VideoFile
import no.highres.streamtv.data.WatchProgress
import java.io.File

/** What the film sheet shows about a file before playing it. */
data class FileDescription(
    val info: MediaInfo?,
    val plan: StreamPlan?,
    val subtitles: List<SubtitleTrack>,
    val imageSubtitleCount: Int,
)

enum class Stage { PREPARING, CONNECTING, PLAYING }

data class NowPlaying(
    val item: Playable,
    val tv: AirPlayReceiver,
    val stage: Stage,
    val positionSec: Double,
    val durationSec: Double,
    val playing: Boolean,
    val subtitle: SubtitleTrack?,
    val subtitleOptions: List<SubtitleTrack>,
)

/** Runs playback on the TV and is the single source of truth for what is playing. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackController(
    private val context: Context,
    private val settings: Settings,
    private val progress: WatchProgress,
) {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate +
            CoroutineExceptionHandler { _, e -> android.util.Log.w("StreamTV", "playback task failed", e) },
    )
    /** All AirPlay traffic goes through one thread so requests never interleave. */
    private val airplay = Dispatchers.IO.limitedParallelism(1)
    private val server = MediaServer()
    private val workRoot = File(context.cacheDir, "stream").apply { deleteRecursively(); mkdirs() }
    private val subtitleLoader = SubtitleLoader(File(context.cacheDir, "subtitles"))

    private val _state = MutableStateFlow<NowPlaying?>(null)
    val state: StateFlow<NowPlaying?> = _state
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages

    private var session: StreamSession? = null
    private var receiver: AirPlayPlayback? = null
    private var pollJob: Job? = null
    private var attempt: Attempt? = null
    @Volatile private var generation = 0
    private var mediaController: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null

    private fun say(id: Int, vararg args: Any) { _messages.tryEmit(context.getString(id, *args)) }

    suspend fun describe(file: VideoFile): FileDescription = withContext(Dispatchers.IO) {
        val info = runCatching { MediaProbe.probe(file.path, file.sizeBytes) }.getOrNull()
        val tracks = ArrayList<SubtitleTrack>()
        file.subtitleFiles.forEach { tracks += SubtitleTrack.External(it) }
        info?.subtitles?.filter { it.isText }?.forEach { tracks += SubtitleTrack.Embedded(it) }
        val images = info?.subtitles?.count { !it.isText } ?: 0
        FileDescription(info, info?.let { StreamPlan.choose(it, needsSubtitles = false) }, tracks, images)
    }

    /** Starts extracting an embedded subtitle early, so pressing play is quick. */
    fun warmUp(file: VideoFile, track: SubtitleTrack?) {
        if (track is SubtitleTrack.Embedded) scope.launch(Dispatchers.IO) { runCatching { subtitleLoader.extract(file.path, track.stream.index) } }
    }

    fun play(item: Playable, tv: AirPlayReceiver, subtitle: SubtitleTrack?, options: List<SubtitleTrack>, startSec: Double) {
        val gen = ++generation
        val old = _state.value
        teardown(saveProgress = old != null && old.item.id != item.id)
        _state.value = NowPlaying(item, tv, Stage.PREPARING, startSec, item.file.durationMs / 1000.0, true, subtitle, options)
        connectSessionService()
        val a = Attempt()
        attempt = a
        // Never cancelled: the blocking AirPlay calls cannot be interrupted, so the attempt
        // checks [Attempt.cancelled] instead and hands what it owns to teardown.
        scope.launch(Dispatchers.IO) {
            try {
                val info = MediaProbe.probe(item.file.path, item.file.sizeBytes) ?: error("could not read file")
                val plan = StreamPlan.choose(info, needsSubtitles = subtitle != null)
                if (plan.mode == DeliveryMode.UNSUPPORTED) throw UnsupportedOperationException()
                val cues = subtitle?.let { runCatching { subtitleLoader.cues(item.file.path, it) }.getOrElse { say(R.string.toast_subtitle_failed); null } }
                if (a.cancelled) return@launch
                val sess = StreamSession(server, workRoot, item.file.path, info, plan)
                a.session = sess
                if (a.cancelled) { sess.close(); return@launch }
                onMain(gen) { if (info.durationSec > 0) _state.value = _state.value?.copy(durationSec = info.durationSec) }
                val label = subtitle?.let { subtitleLabel(it) }
                val startAt = sess.start(startSec, cues, label, subtitle?.language)
                if (a.cancelled) return@launch
                if (!onMain(gen) { session = sess; _state.value = _state.value?.copy(stage = Stage.CONNECTING) }) return@launch
                val creds = settings.credentials(tv.id) ?: throw AirPlayException(AirPlayException.Reason.AUTH_FAILED, "not paired")
                val r = withContext(airplay) {
                    AirPlayPlayback.start(tv.host, tv.port, creds, startAt) { ip -> "http://$ip:${server.port}${sess.urlPath}" }
                }
                a.receiver = r
                if (a.cancelled) { withContext(airplay) { runCatching { r.stop() } }; return@launch }
                onMain(gen) {
                    receiver = r
                    _state.value = _state.value?.copy(stage = Stage.PLAYING, playing = true)
                    pollJob = scope.launch { poll(gen) }
                }
            } catch (e: UnsupportedOperationException) {
                onMain(gen) { teardown(false); _state.value = null; say(R.string.toast_unsupported) }
            } catch (e: Exception) {
                if (a.cancelled) return@launch
                onMain(gen) {
                    teardown(false)
                    _state.value = null
                    say(R.string.toast_play_failed, tv.name, e.message ?: e.javaClass.simpleName)
                }
            }
        }
    }

    /** Runs [block] on the main thread if [gen] is still current; returns whether it ran. */
    private suspend fun onMain(gen: Int, block: () -> Unit): Boolean = withContext(Dispatchers.Main) {
        if (gen != generation) false else { block(); true }
    }

    private suspend fun poll(gen: Int) {
        var seenMedia = false
        var missing = 0
        var tick = 0
        var waited = 0
        while (scope.isActive && gen == generation) {
            delay(1000)
            val r = receiver ?: return
            val s = session ?: return
            val info = runCatching { withContext(airplay) { r.playbackInfo() } }.getOrNull()
            if (gen != generation) return
            val cur = _state.value ?: return
            if (info == null || info.error != null) {
                if (++missing >= 3 || info?.error != null) return finish(gen, cur)
                continue
            }
            if (info.hasMedia) {
                seenMedia = true
                missing = 0
                val film = s.offsetSec + info.position
                _state.value = cur.copy(positionSec = film, playing = info.isPlaying)
                if (++tick % 5 == 0) {
                    progress.save(cur.item.id, film, cur.durationSec)
                    withContext(Dispatchers.IO) { s.pruneIfLow(info.position) }
                }
            } else if (seenMedia && ++missing >= 3) {
                return finish(gen, cur)
            } else if (!seenMedia && ++waited >= 45) {
                // The TV never loaded the video and said nothing about why.
                return finish(gen, cur)
            }
        }
    }

    /** The TV stopped on its own (ended, or the remote's Menu button). */
    private fun finish(gen: Int, cur: NowPlaying) {
        if (gen != generation) return
        progress.save(cur.item.id, cur.positionSec, cur.durationSec)
        val nearEnd = cur.durationSec > 0 && cur.durationSec - cur.positionSec < 180
        generation++
        teardown(false)
        _state.value = null
        say(if (nearEnd) R.string.toast_ended else R.string.toast_stopped, cur.item.file.name.title)
    }

    fun setPlaying(play: Boolean) {
        val r = receiver ?: return
        _state.value = _state.value?.copy(playing = play)
        scope.launch { runCatching { withContext(airplay) { r.setRate(play) } } }
    }

    fun togglePlay() { _state.value?.let { setPlaying(!it.playing) } }

    fun skip(deltaSec: Double) { _state.value?.let { seekTo(it.positionSec + deltaSec) } }

    fun seekTo(filmSec: Double) {
        val cur = _state.value ?: return
        val s = session ?: return
        val r = receiver ?: return
        val target = filmSec.coerceIn(0.0, (cur.durationSec - 5).coerceAtLeast(0.0))
        val (until, complete) = s.produced()
        if (s.isHls && (target < s.earliestSec || (!complete && target > until - 15))) {
            // Outside what is remuxed so far: restart the stream at the new point.
            play(cur.item, cur.tv, cur.subtitle, cur.subtitleOptions, target)
            return
        }
        _state.value = cur.copy(positionSec = target)
        scope.launch { runCatching { withContext(airplay) { r.seek(target - s.offsetSec) } } }
    }

    fun setSubtitle(track: SubtitleTrack?) {
        val cur = _state.value ?: return
        play(cur.item, cur.tv, track, cur.subtitleOptions, cur.positionSec)
    }

    fun cycleSubtitle() {
        val cur = _state.value ?: return
        val all: List<SubtitleTrack?> = cur.subtitleOptions + listOf(null)
        val i = all.indexOfFirst { it?.key == cur.subtitle?.key }
        setSubtitle(all[(i + 1) % all.size])
    }

    fun stop() {
        val cur = _state.value ?: return
        generation++
        teardown(saveProgress = true)
        _state.value = null
        say(R.string.toast_stopped, cur.item.file.name.title)
    }

    private fun teardown(saveProgress: Boolean) {
        val cur = _state.value
        if (saveProgress && cur != null && cur.stage == Stage.PLAYING) progress.save(cur.item.id, cur.positionSec, cur.durationSec)
        val a = attempt; attempt = null
        a?.cancelled = true
        pollJob?.cancel(); pollJob = null
        receiver = null
        session = null
        if (a != null) scope.launch(airplay) { a.release() }
        if (cur != null && _state.value == cur) disconnectLater()
    }

    fun subtitleLabel(track: SubtitleTrack): String = when (track) {
        is SubtitleTrack.External -> languageName(track.language) ?: track.file.fileName.substringBeforeLast('.')
        is SubtitleTrack.Embedded -> track.stream.title ?: languageName(track.language) ?: context.getString(R.string.subtitle_embedded)
        is SubtitleTrack.Picked -> track.name.substringBeforeLast('.')
    }

    fun languageName(code: String?): String? = when (code) {
        null -> null
        "no" -> "Norwegian"
        "en" -> "English"
        "sv" -> "Swedish"
        "da" -> "Danish"
        else -> java.util.Locale(code).getDisplayLanguage(java.util.Locale.ENGLISH).replaceFirstChar { it.uppercase() }
    }

    /** Binding a controller starts the media session service, which shows the notification and lock screen controls. */
    private fun connectSessionService() {
        if (mediaController != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        mediaController = MediaController.Builder(context, token).buildAsync()
    }

    private fun disconnectLater() {
        scope.launch {
            delay(1500)
            if (_state.value == null) {
                mediaController?.let { f -> runCatching { MediaController.releaseFuture(f) } }
                mediaController = null
            }
        }
    }

    /**
     * One press of play. The worker sets a field and then checks [cancelled]; teardown sets
     * [cancelled] and then releases the fields, so one of them always cleans up.
     */
    private class Attempt {
        @Volatile var cancelled = false
        @Volatile var session: StreamSession? = null
        @Volatile var receiver: AirPlayPlayback? = null

        fun release() {
            runCatching { receiver?.stop() }
            runCatching { session?.close() }
        }
    }
}
