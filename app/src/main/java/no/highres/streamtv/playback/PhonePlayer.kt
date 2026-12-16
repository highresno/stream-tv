package no.highres.streamtv.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import no.highres.streamtv.core.stream.SubtitleStream
import no.highres.streamtv.core.subtitle.Subtitles
import no.highres.streamtv.data.Playable
import no.highres.streamtv.data.WatchProgress
import java.io.File

/** A video for the phone player: a library item, or a file opened from another app ([item] null). */
data class PhoneVideo(val key: String, val uri: Uri, val title: String, val item: Playable?)

/** One subtitle or audio choice in the player menu. [subtitleKey] links it to a [SubtitleTrack] when known. */
data class TrackChoice(val id: String, val label: String, val subtitleKey: String? = null)

data class PhoneState(
    val video: PhoneVideo,
    val positionSec: Double = 0.0,
    val durationSec: Double = 0.0,
    val playing: Boolean = true,
    val buffering: Boolean = true,
    val ended: Boolean = false,
    val subtitles: List<TrackChoice> = emptyList(),
    val subtitleId: String? = null,
    val audio: List<TrackChoice> = emptyList(),
    val audioId: String? = null,
    /** Video width / height, for picture-in-picture. */
    val aspect: Float = 16f / 9f,
) {
    /** The [SubtitleTrack] key of the chosen subtitle, for handing playback over to the TV. */
    val subtitleKey: String? get() = subtitles.firstOrNull { it.id == subtitleId }?.subtitleKey
}

/**
 * Plays video on the phone with Media3 ExoPlayer (FFmpeg decodes audio the phone can't).
 * Single source of truth for the phone player; saves to the same [WatchProgress] as the TV.
 */
@OptIn(UnstableApi::class)
class PhonePlayer(private val context: Context, private val progress: WatchProgress) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val subsDir = File(context.cacheDir, "phone-subtitles")
    private val subtitleLoader = SubtitleLoader(File(context.cacheDir, "subtitles"))

    private val _state = MutableStateFlow<PhoneState?>(null)
    val state: StateFlow<PhoneState?> = _state
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages

    /** The ExoPlayer while something is open; the screen attaches its surface to it. */
    private val _player = MutableStateFlow<ExoPlayer?>(null)
    val player: StateFlow<ExoPlayer?> = _player

    private var tickJob: Job? = null
    private var openJob: Job? = null
    /** Track id → (group, index) for the current tracks. */
    private var trackMap: Map<String, Pair<Tracks.Group, Int>> = emptyMap()
    private var pending: Pending? = null

    /** What to select once the file's tracks are known. */
    private class Pending(val subtitle: SubtitleTrack?, val embedded: List<SubtitleStream>)

    /**
     * Opens [video] at [startSec]. [subtitle] is the wanted subtitle (null = off); [options] are the
     * external and picked subtitles to add; [embedded] are all subtitle streams in the file, in order.
     */
    fun open(
        video: PhoneVideo,
        subtitle: SubtitleTrack?,
        options: List<SubtitleTrack>,
        embedded: List<SubtitleStream>,
        startSec: Double,
        keepFileDefaultSubtitle: Boolean = false,
    ) {
        saveProgress()
        val p = _player.value ?: create().also { _player.value = it }
        p.stop()
        _state.value = PhoneState(video)
        pending = if (keepFileDefaultSubtitle) null else Pending(subtitle, embedded)
        trackMap = emptyMap()
        openJob?.cancel()
        openJob = scope.launch {
            val sideloaded = withContext(Dispatchers.IO) {
                options.filter { it !is SubtitleTrack.Embedded }.mapNotNull { t -> runCatching { sideload(video, t) }.getOrNull() }
            }
            val item = MediaItem.Builder().setUri(video.uri).setMediaId(video.key).setSubtitleConfigurations(sideloaded).build()
            p.setMediaItem(item, (startSec * 1000).toLong())
            p.prepare()
            p.playWhenReady = true
        }
        startTicking()
    }

    /** Sideloaded subtitles go in as WebVTT, decoded with the same charset detection the TV path uses. */
    private fun sideload(video: PhoneVideo, track: SubtitleTrack): MediaItem.SubtitleConfiguration {
        val cues = subtitleLoader.cues(video.uri.path ?: "", track)
        subsDir.mkdirs()
        val out = File(subsDir, "${track.key.hashCode()}.vtt")
        out.writeText(Subtitles.toWebVtt(cues))
        return MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(out))
            .setMimeType(MimeTypes.TEXT_VTT)
            .setId(track.key)
            .setLanguage(track.language)
            .setLabel(subtitleLabelFor(track))
            .build()
    }

    private fun subtitleLabelFor(track: SubtitleTrack): String = when (track) {
        is SubtitleTrack.External -> languageName(track.language) ?: track.file.fileName.substringBeforeLast('.')
        is SubtitleTrack.Picked -> track.name.substringBeforeLast('.')
        is SubtitleTrack.Embedded -> track.stream.title ?: languageName(track.language) ?: context.getString(R.string.subtitle_embedded)
    }

    private fun create(): ExoPlayer {
        val renderers = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
        val audio = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
        return ExoPlayer.Builder(context, renderers)
            .setAudioAttributes(audio, true)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(SKIP_MS)
            .setSeekForwardIncrementMs(SKIP_MS)
            .build()
            .also { it.addListener(listener) }
    }

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) { refresh(); if (!isPlaying) saveProgress() }
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = refresh()

        override fun onPlaybackStateChanged(playbackState: Int) {
            refresh()
            if (playbackState == Player.STATE_ENDED) saveProgress()
        }

        override fun onTracksChanged(tracks: Tracks) = readTracks(tracks)

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                val ratio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                _state.value = _state.value?.copy(aspect = ratio)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            _messages.tryEmit(context.getString(R.string.toast_phone_failed, error.errorCodeName))
            close()
        }
    }

    private fun refresh() {
        val p = _player.value ?: return
        val cur = _state.value ?: return
        val dur = p.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.div(1000.0) ?: cur.durationSec
        _state.value = cur.copy(
            positionSec = p.currentPosition / 1000.0,
            durationSec = dur,
            playing = p.playWhenReady,
            buffering = p.playbackState == Player.STATE_BUFFERING || p.playbackState == Player.STATE_IDLE,
            ended = p.playbackState == Player.STATE_ENDED,
        )
    }

    private fun startTicking() {
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            var n = 0
            while (isActive) {
                delay(500)
                refresh()
                if (++n % 10 == 0 && _player.value?.isPlaying == true) saveProgress()
            }
        }
    }

    private fun readTracks(tracks: Tracks) {
        val cur = _state.value ?: return
        val map = LinkedHashMap<String, Pair<Tracks.Group, Int>>()
        val subs = ArrayList<TrackChoice>()
        val audio = ArrayList<TrackChoice>()
        val p = pending
        // Embedded subtitle groups, in file order, map onto the probed streams when the counts match.
        val embeddedGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && SubtitleTrack.sideloadedKey(it.getTrackFormat(0).id) == null }
        val streams = p?.embedded ?: emptyList()
        var subtitleId: String? = null
        var audioId: String? = null
        tracks.groups.forEachIndexed { gi, g ->
            for (ti in 0 until g.length) {
                if (!g.isTrackSupported(ti)) continue
                val f = g.getTrackFormat(ti)
                val id = "$gi:$ti"
                when (g.type) {
                    C.TRACK_TYPE_TEXT -> {
                        val sideKey = SubtitleTrack.sideloadedKey(f.id)
                        val embIdx = embeddedGroups.indexOf(g)
                        val stream = if (embIdx >= 0 && embeddedGroups.size == streams.size) streams[embIdx] else null
                        val key = sideKey ?: stream?.takeIf { it.isText }?.let { SubtitleTrack.Embedded(it).key }
                        val label = f.label ?: stream?.title ?: languageName(f.language) ?: context.getString(R.string.track_number, subs.size + 1)
                        subs += TrackChoice(id, label, key)
                        map[id] = g to ti
                        if (g.isTrackSelected(ti)) subtitleId = id
                    }
                    C.TRACK_TYPE_AUDIO -> {
                        val parts = listOfNotNull(
                            f.label ?: languageName(f.language),
                            channelsLabel(f.channelCount),
                            codecLabel(f.sampleMimeType),
                        )
                        audio += TrackChoice(id, parts.joinToString(" · ").ifEmpty { context.getString(R.string.track_number, audio.size + 1) })
                        map[id] = g to ti
                        if (g.isTrackSelected(ti)) audioId = id
                    }
                }
            }
        }
        trackMap = map
        _state.value = cur.copy(subtitles = subs, audio = audio, subtitleId = subtitleId, audioId = audioId)
        if (p != null && tracks.groups.isNotEmpty()) {
            pending = null
            val want = p.subtitle
            val match = want?.let { w ->
                subs.firstOrNull { it.subtitleKey == w.key }
                    ?: languageName(w.language)?.let { lang ->
                        subs.firstOrNull { c -> trackMap[c.id]?.let { (g, i) -> languageName(g.getTrackFormat(i).language) } == lang }
                    }
            }
            selectSubtitle(match?.id)
        }
    }

    private fun channelsLabel(n: Int): String? = when {
        n == Format_NO_VALUE || n <= 0 -> null
        n == 1 -> "Mono"
        n == 2 -> "Stereo"
        n == 6 -> "5.1"
        n == 8 -> "7.1"
        else -> "${n}ch"
    }

    private fun codecLabel(mime: String?): String? = when (mime) {
        MimeTypes.AUDIO_AAC -> "AAC"
        MimeTypes.AUDIO_AC3 -> "AC-3"
        MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "E-AC-3"
        MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS -> "DTS"
        MimeTypes.AUDIO_TRUEHD -> "TrueHD"
        MimeTypes.AUDIO_OPUS -> "Opus"
        MimeTypes.AUDIO_FLAC -> "FLAC"
        MimeTypes.AUDIO_MPEG -> "MP3"
        else -> null
    }

    /** Chooses a subtitle by [TrackChoice.id]; null turns subtitles off. */
    fun selectSubtitle(id: String?) = select(C.TRACK_TYPE_TEXT, id)

    fun selectAudio(id: String) = select(C.TRACK_TYPE_AUDIO, id)

    private fun select(type: Int, id: String?) {
        val p = _player.value ?: return
        val target = id?.let { trackMap[it] }
        val params = p.trackSelectionParameters.buildUpon()
        if (target == null) {
            params.setTrackTypeDisabled(type, true)
        } else {
            params.setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(target.first.mediaTrackGroup, target.second))
        }
        p.trackSelectionParameters = params.build()
        _state.value = _state.value?.let { if (type == C.TRACK_TYPE_TEXT) it.copy(subtitleId = target?.let { id }) else it.copy(audioId = id) }
    }

    fun setPlaying(play: Boolean) {
        val p = _player.value ?: return
        if (play && p.playbackState == Player.STATE_ENDED) p.seekTo(0)
        p.playWhenReady = play
        refresh()
    }

    fun togglePlay() { _state.value?.let { setPlaying(!it.playing) } }
    fun pause() = setPlaying(false)

    fun skip(deltaSec: Double) { _state.value?.let { seekTo(it.positionSec + deltaSec) } }

    fun seekTo(sec: Double) {
        val p = _player.value ?: return
        val dur = _state.value?.durationSec ?: 0.0
        val target = if (dur > 0) sec.coerceIn(0.0, dur) else sec.coerceAtLeast(0.0)
        p.seekTo((target * 1000).toLong())
        refresh()
    }

    private fun saveProgress() {
        val p = _player.value ?: return
        val cur = _state.value ?: return
        val dur = p.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.div(1000.0) ?: return
        val pos = if (p.playbackState == Player.STATE_ENDED) dur else p.currentPosition / 1000.0
        progress.save(cur.video.key, pos, dur)
    }

    /** Stops, saves where it was left and frees the decoder. Returns the last state. */
    fun close(): PhoneState? {
        refresh()
        saveProgress()
        val last = _state.value
        openJob?.cancel()
        tickJob?.cancel(); tickJob = null
        _player.value?.let { it.removeListener(listener); it.release() }
        _player.value = null
        _state.value = null
        trackMap = emptyMap()
        pending = null
        return last
    }

    private companion object {
        const val SKIP_MS = 10_000L
        const val Format_NO_VALUE = androidx.media3.common.Format.NO_VALUE
    }
}
