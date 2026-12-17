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
import no.highres.streamtv.BuildConfig
import no.highres.streamtv.R
import no.highres.streamtv.core.airplay.PlaybackReport
import no.highres.streamtv.core.airplay.TvCapabilities
import no.highres.streamtv.core.airplay.TvVideoProblem
import no.highres.streamtv.core.stream.VideoStream
import no.highres.streamtv.core.airplay.AirPlayException
import no.highres.streamtv.core.airplay.AirPlayPlayback
import no.highres.streamtv.core.airplay.AirPlayReceiver
import no.highres.streamtv.core.http.MediaServer
import no.highres.streamtv.core.stream.DeliveryMode
import no.highres.streamtv.core.stream.MediaInfo
import no.highres.streamtv.core.stream.StreamPlan
import no.highres.streamtv.core.subtitle.Cue
import no.highres.streamtv.core.subtitle.SubtitleSync
import no.highres.streamtv.data.OnlineSubtitleFiles
import no.highres.streamtv.data.Playable
import no.highres.streamtv.data.SubtitleOffsets
import no.highres.streamtv.data.isLink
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

/** Playback on the TV failed in a way worth explaining; [details] is the copyable report. */
data class PlaybackProblem(val tvName: String, val message: String, val details: String?)

/** Thrown when we know up front that the TV can't show the picture. */
private class TvCantPlay(val text: String) : Exception(text)

data class NowPlaying(
    val item: Playable,
    val tv: AirPlayReceiver,
    val stage: Stage,
    val positionSec: Double,
    val durationSec: Double,
    val playing: Boolean,
    val subtitle: SubtitleTrack?,
    val subtitleOptions: List<SubtitleTrack>,
    /** Timing offset of [subtitle]; positive shows it later. */
    val subtitleOffsetMs: Long = 0,
)

/** Runs playback on the TV and is the single source of truth for what is playing. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackController(
    private val context: Context,
    private val settings: Settings,
    private val progress: WatchProgress,
    private val offsets: SubtitleOffsets,
    private val onlineFiles: OnlineSubtitleFiles,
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
    private val _finished = MutableSharedFlow<NowPlaying>(extraBufferCapacity = 1)
    /** Playback on the TV that ran to the end (not stopped by the user). */
    val finished: SharedFlow<NowPlaying> = _finished
    private val _problem = MutableStateFlow<PlaybackProblem?>(null)
    val problem: StateFlow<PlaybackProblem?> = _problem
    /** Timeline of the current TV playback, for [problem]. */
    @Volatile private var report: PlaybackReport? = null

    fun dismissProblem() { _problem.value = null }

    private fun newReport(item: Playable, tv: AirPlayReceiver): PlaybackReport {
        val header = "Stream TV ${BuildConfig.VERSION_NAME} ${BuildConfig.CHANNEL} ${BuildConfig.GIT_SHA.take(7)} – TV playback\n" +
            "TV: ${tv.name}, model ${tv.model.ifEmpty { "?" }}, tvOS ${tv.txt["osvers"] ?: "?"}, ${tv.host}:${tv.port}\n" +
            "File: ${item.file.name.title} (${item.file.sizeBytes / 1_000_000} MB)"
        return PlaybackReport(header).also { r ->
            report = r
            server.onRequest = { line -> r.note("TV: $line") }
        }
    }

    private fun fail(tv: AirPlayReceiver, message: String, outcome: String) {
        val details = report?.describe(outcome)
        details?.let { android.util.Log.w("StreamTV", it) }
        _problem.value = PlaybackProblem(tv.name, message, details)
    }

    private fun cantPlayText(tv: AirPlayReceiver, v: VideoStream, why: TvVideoProblem): String {
        val model = TvCapabilities.label(tv.model) ?: tv.model
        return when (why) {
            TvVideoProblem.HEVC -> context.getString(R.string.tv_cant_hevc, tv.name, model)
            TvVideoProblem.RESOLUTION -> context.getString(R.string.tv_cant_resolution, tv.name, model, v.width, v.height)
            TvVideoProblem.TEN_BIT_H264 -> context.getString(R.string.tv_cant_10bit)
        }
    }

    private var session: StreamSession? = null
    private var receiver: AirPlayPlayback? = null
    private var pollJob: Job? = null
    private var attempt: Attempt? = null
    @Volatile private var generation = 0
    private var mediaController: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null
    private var offsetJob: Job? = null
    /** When the TV last reported its position (elapsed realtime), to estimate the position between polls. */
    @Volatile private var positionAt = 0L

    private fun say(id: Int, vararg args: Any) { _messages.tryEmit(context.getString(id, *args)) }

    suspend fun describe(file: VideoFile): FileDescription = withContext(Dispatchers.IO) {
        val info = runCatching { MediaProbe.probe(file.path, file.sizeBytes) }.getOrNull()
        val tracks = ArrayList<SubtitleTrack>()
        file.subtitleFiles.forEach { tracks += SubtitleTrack.External(it) }
        info?.subtitles?.filter { it.isText }?.forEach { tracks += SubtitleTrack.Embedded(it) }
        tracks += onlineFiles.list(file.path)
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
        val offset = offsets[item.id, subtitle?.key]
        _state.value = NowPlaying(item, tv, Stage.PREPARING, startSec, item.file.durationMs / 1000.0, true, subtitle, options, offset)
        connectSessionService()
        val a = Attempt()
        attempt = a
        _problem.value = null
        val r0 = newReport(item, tv)
        if (item.isLink) return playLink(gen, a, item, tv, startSec)
        // Never cancelled: the blocking AirPlay calls cannot be interrupted, so the attempt
        // checks [Attempt.cancelled] instead and hands what it owns to teardown.
        scope.launch(Dispatchers.IO) {
            try {
                val info = MediaProbe.probe(item.file.path, item.file.sizeBytes) ?: error("could not read file")
                val plan = StreamPlan.choose(info, needsSubtitles = subtitle != null)
                r0.note("File: ${info.container}, ${"%.0f".format(info.durationSec)} s, video ${info.video?.let { "${it.codec} ${it.tag} ${it.width}x${it.height}${if (it.tenBit) " 10-bit" else ""}" }}, " +
                    "audio ${info.audio.joinToString { "${it.codec} ${it.channels}ch${if (it.isDefault) "*" else ""}" }}")
                r0.note("Plan: ${plan.mode}, audio ${plan.audioAction}, start ${"%.1f".format(startSec)} s, subtitles ${subtitle != null}")
                if (plan.mode == DeliveryMode.UNSUPPORTED) throw UnsupportedOperationException()
                info.video?.let { v -> TvCapabilities.problem(tv, v)?.let { throw TvCantPlay(cantPlayText(tv, v, it)) } }
                val cues = subtitle?.let { runCatching { SubtitleSync.shift(subtitleLoader.cues(item.file.path, it), offset) }.getOrElse { say(R.string.toast_subtitle_failed); null } }
                if (a.cancelled) return@launch
                val sess = StreamSession(server, workRoot, item.file.path, info, plan)
                a.session = sess
                if (a.cancelled) { sess.close(); return@launch }
                onMain(gen) { if (info.durationSec > 0) _state.value = _state.value?.copy(durationSec = info.durationSec) }
                val label = subtitle?.let { subtitleLabel(it) }
                val startAt = sess.start(startSec, cues, label, subtitle?.language)
                r0.note("Stream ready: HLS ${sess.isHls}, keyframe ${"%.2f".format(sess.offsetSec)} s, TV starts at ${"%.2f".format(startAt)} s")
                if (a.cancelled) return@launch
                if (!onMain(gen) { session = sess; _state.value = _state.value?.copy(stage = Stage.CONNECTING) }) return@launch
                val creds = settings.credentials(tv.id) ?: throw AirPlayException(AirPlayException.Reason.AUTH_FAILED, "not paired")
                val r = withContext(airplay) {
                    AirPlayPlayback.start(tv.host, tv.port, creds, startAt) { ip -> "http://$ip:${server.port}${sess.urlPath}".also { r0.note("Play $it") } }
                }
                r0.note("TV accepted /play")
                a.receiver = r
                if (a.cancelled) { withContext(airplay) { runCatching { r.stop() } }; return@launch }
                onMain(gen) {
                    receiver = r
                    _state.value = _state.value?.copy(stage = Stage.PLAYING, playing = true)
                    pollJob = scope.launch { poll(gen) }
                }
            } catch (e: UnsupportedOperationException) {
                onMain(gen) { teardown(false); _state.value = null; say(R.string.toast_unsupported) }
            } catch (e: TvCantPlay) {
                onMain(gen) { teardown(false); _state.value = null; fail(tv, e.text, "Refused before playing: ${e.text}") }
            } catch (e: Exception) {
                if (a.cancelled) return@launch
                r0.note("Failed: ${e.javaClass.simpleName}: ${e.message}")
                onMain(gen) {
                    teardown(false)
                    _state.value = null
                    fail(tv, context.getString(R.string.toast_play_failed, tv.name, e.message ?: e.javaClass.simpleName), "Failed to start")
                }
            }
        }
    }

    /** A web link: the TV fetches the address itself (HLS or MP4), so there is no stream session on the phone. */
    private fun playLink(gen: Int, a: Attempt, item: Playable, tv: AirPlayReceiver, startSec: Double) {
        val r0 = report ?: newReport(item, tv)
        scope.launch(Dispatchers.IO) {
            try {
                if (!onMain(gen) { _state.value = _state.value?.copy(stage = Stage.CONNECTING) }) return@launch
                val creds = settings.credentials(tv.id) ?: throw AirPlayException(AirPlayException.Reason.AUTH_FAILED, "not paired")
                val r = withContext(airplay) { AirPlayPlayback.start(tv.host, tv.port, creds, startSec) { item.file.path } }
                a.receiver = r
                if (a.cancelled) { withContext(airplay) { runCatching { r.stop() } }; return@launch }
                onMain(gen) {
                    receiver = r
                    _state.value = _state.value?.copy(stage = Stage.PLAYING, playing = true)
                    pollJob = scope.launch { poll(gen) }
                }
            } catch (e: Exception) {
                if (a.cancelled) return@launch
                r0.note("Failed: ${e.javaClass.simpleName}: ${e.message}")
                onMain(gen) {
                    teardown(false)
                    _state.value = null
                    fail(tv, context.getString(R.string.toast_play_failed, tv.name, e.message ?: e.javaClass.simpleName), "Failed to start")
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
        var lastRaw = ""
        while (scope.isActive && gen == generation) {
            delay(1000)
            val r = receiver ?: return
            val s = session
            if (s == null && !(_state.value?.item?.isLink ?: false)) return
            val result = runCatching { withContext(airplay) { r.playbackInfo() } }
            val info = result.getOrNull()
            if (gen != generation) return
            val cur = _state.value ?: return
            // Log the TV's answers until it plays, without repeating the same answer.
            if (!seenMedia || info?.hasMedia != true) {
                val raw = info?.raw ?: "no answer: ${result.exceptionOrNull()?.message}"
                if (raw != lastRaw) { report?.note("playback-info $raw"); lastRaw = raw }
            }
            if (info == null || info.error != null) {
                if (++missing >= 3 || info?.error != null) return finish(gen, cur, failed = !seenMedia || info?.error != null, why = info?.error)
                continue
            }
            if (info.hasMedia) {
                seenMedia = true
                missing = 0
                val film = (s?.offsetSec ?: 0.0) + info.position
                val duration = if (cur.durationSec <= 0 && info.duration > 0 && info.duration.isFinite()) info.duration else cur.durationSec
                _state.value = cur.copy(positionSec = film, playing = info.isPlaying, durationSec = duration)
                positionAt = android.os.SystemClock.elapsedRealtime()
                if (++tick % 5 == 0) {
                    progress.save(cur.item.id, film, duration)
                    if (s != null) withContext(Dispatchers.IO) { s.pruneIfLow(info.position) }
                }
            } else if (seenMedia && ++missing >= 3) {
                return finish(gen, cur)
            } else if (!seenMedia && ++waited >= NEVER_LOADED_SEC) {
                // The TV never loaded the video and said nothing about why.
                return finish(gen, cur, failed = true, why = "never loaded the video in $NEVER_LOADED_SEC s")
            }
        }
    }

    /** The TV stopped on its own (ended, or the remote's Menu button). */
    private fun finish(gen: Int, cur: NowPlaying, failed: Boolean = false, why: String? = null) {
        if (gen != generation) return
        if (failed) {
            generation++
            teardown(false)
            _state.value = null
            fail(cur.tv, context.getString(R.string.tv_never_loaded, cur.tv.name), "TV gave up: ${why ?: "stopped answering"}")
            return
        }
        progress.save(cur.item.id, cur.positionSec, cur.durationSec)
        val nearEnd = cur.durationSec > 0 && cur.durationSec - cur.positionSec < 180
        generation++
        teardown(false)
        _state.value = null
        say(if (nearEnd) R.string.toast_ended else R.string.toast_stopped, cur.item.file.name.title)
        if (nearEnd) _finished.tryEmit(cur)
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
        val r = receiver ?: return
        val target = if (cur.durationSec <= 0) filmSec.coerceAtLeast(0.0) else filmSec.coerceIn(0.0, (cur.durationSec - 5).coerceAtLeast(0.0))
        val s = session
        if (s == null) {
            if (!cur.item.isLink) return
            _state.value = cur.copy(positionSec = target)
            scope.launch { runCatching { withContext(airplay) { r.seek(target) } } }
            return
        }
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

    /** The TV's position now, estimated from the last poll (once a second) while it plays. */
    fun positionMs(): Long {
        val cur = _state.value ?: return 0L
        val since = if (cur.playing && cur.stage == Stage.PLAYING && positionAt > 0) android.os.SystemClock.elapsedRealtime() - positionAt else 0L
        return (cur.positionSec * 1000).toLong() + since.coerceIn(0L, 2000L)
    }

    /** Unshifted cues of the subtitle on the TV, for the sync panel; null when there is none. */
    suspend fun syncCues(): List<Cue>? {
        val cur = _state.value ?: return null
        val track = cur.subtitle ?: return null
        return runCatching { withContext(Dispatchers.IO) { subtitleLoader.cues(cur.item.file.path, track) } }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    /**
     * Saves a new offset for the subtitle on the TV. The TV only reads subtitles when a stream starts,
     * so the stream restarts at the same second shortly after the last change.
     */
    fun setSubtitleOffset(offsetMs: Long) {
        val cur = _state.value ?: return
        val track = cur.subtitle ?: return
        val clamped = SubtitleSync.clamp(offsetMs)
        offsets.set(cur.item.id, track.key, clamped)
        _state.value = cur.copy(subtitleOffsetMs = clamped)
        offsetJob?.cancel()
        offsetJob = scope.launch {
            delay(TV_RELOAD_DELAY_MS)
            val now = _state.value ?: return@launch
            if (now.item.id == cur.item.id && now.subtitle?.key == track.key) play(now.item, now.tv, now.subtitle, now.subtitleOptions, now.positionSec)
        }
    }

    /** Adds a downloaded subtitle to what is playing on the TV and switches to it. */
    fun addSubtitle(track: SubtitleTrack) {
        val cur = _state.value ?: return
        play(cur.item, cur.tv, track, cur.subtitleOptions.filter { it.key != track.key } + track, cur.positionSec)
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
        is SubtitleTrack.Downloaded -> downloadedLabel(context, track)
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
    private companion object {
        /** Restarting the TV stream takes a few seconds, so wait a little longer for the last press. */
        const val TV_RELOAD_DELAY_MS = 1500L
        /** How long the TV may show its spinner before we give up (it reports nothing meanwhile). */
        const val NEVER_LOADED_SEC = 90
    }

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
