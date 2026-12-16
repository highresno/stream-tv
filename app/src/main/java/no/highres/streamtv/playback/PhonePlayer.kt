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
import no.highres.streamtv.core.subtitle.Cue
import no.highres.streamtv.core.subtitle.SubtitleSync
import no.highres.streamtv.core.subtitle.Subtitles
import no.highres.streamtv.data.SubtitleOffsets
import no.highres.streamtv.data.Playable
import no.highres.streamtv.data.WatchProgress
import java.io.File

/**
 * A video for the phone player: a library item, a file opened from another app, or a web link
 * ([item] null for the last two). [mimeType] is set for HLS and DASH links.
 */
data class PhoneVideo(val key: String, val uri: Uri, val title: String, val item: Playable?, val mimeType: String? = null) {
    val isLink: Boolean get() = uri.scheme == "http" || uri.scheme == "https"
}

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
    /** Timing offset of the chosen subtitle; positive shows it later. */
    val subtitleOffsetMs: Long = 0,
) {
    /** The [SubtitleTrack] key of the chosen subtitle, for handing playback over to the TV. */
    val subtitleKey: String? get() = subtitles.firstOrNull { it.id == subtitleId }?.subtitleKey
}

/**
 * Plays video on the phone with Media3 ExoPlayer (FFmpeg decodes audio the phone can't).
 * Single source of truth for the phone player; saves to the same [WatchProgress] as the TV.
 */
@OptIn(UnstableApi::class)
class PhonePlayer(private val context: Context, private val progress: WatchProgress, private val offsets: SubtitleOffsets) {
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

    /** What to select once the file's tracks are known. [audioLabel] keeps the audio choice over a reload. */
    private class Pending(val subtitleKey: String?, val subtitleLanguage: String?, val audioLabel: String? = null)

    /** External, picked and downloaded subtitles of the open video, and its embedded streams in file order. */
    private var options: List<SubtitleTrack> = emptyList()
    private var embedded: List<SubtitleStream> = emptyList()
    /** Embedded streams copied out to files so their timing can be shifted (by [SubtitleTrack.key]). */
    private var shiftedEmbedded: Set<String> = emptySet()
    /** Unshifted cues per subtitle key, so a new offset does not re-read the file. */
    private val cueCache = HashMap<String, List<Cue>>()
    private var reloadJob: Job? = null
    /** The subtitle the sync panel is adjusting; stays put while the player reloads. */
    private var syncKey: String? = null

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
        pending = if (keepFileDefaultSubtitle) null else Pending(subtitle?.key, subtitle?.language)
        trackMap = emptyMap()
        this.options = options.filter { it !is SubtitleTrack.Embedded }
        this.embedded = embedded
        // Embedded subtitles with a saved offset are copied out at once, so the offset applies from the start.
        shiftedEmbedded = if (video.uri.scheme != "file") emptySet() else
            embedded.filter { it.isText }.map { SubtitleTrack.Embedded(it).key }.filter { offsets[video.key, it] != 0L }.toSet()
        syncKey = null
        synchronized(cueCache) { cueCache.clear() }
        subsDir.listFiles()?.forEach { it.delete() }
        reloadJob?.cancel()
        openJob?.cancel()
        openJob = scope.launch { load(video, (startSec * 1000).toLong(), playWhenReady = true) }
        startTicking()
    }

    /**
     * Builds the media item with all sideloaded subtitles (each with its own offset) and prepares it.
     * Null [positionMs] / [playWhenReady] mean "where the player is now", read after the file work.
     */
    private suspend fun load(video: PhoneVideo, positionMs: Long?, playWhenReady: Boolean?) {
        val embeddedTracks = embedded.filter { SubtitleTrack.Embedded(it).key in shiftedEmbedded }.map { SubtitleTrack.Embedded(it) }
        val sideloaded = withContext(Dispatchers.IO) {
            (options + embeddedTracks).mapNotNull { t -> runCatching { sideload(video, t) }.getOrNull() }
        }
        val p = _player.value ?: return
        if (_state.value?.video != video) return
        val position = positionMs ?: p.currentPosition
        val play = playWhenReady ?: p.playWhenReady
        val item = MediaItem.Builder().setUri(video.uri).setMediaId(video.key).setSubtitleConfigurations(sideloaded)
            .apply { video.mimeType?.let { setMimeType(it) } }.build()
        p.setMediaItem(item, position)
        p.prepare()
        p.playWhenReady = play
    }

    /**
     * Sideloaded subtitles go in as WebVTT, decoded with the same charset detection the TV path uses,
     * shifted by the offset saved for this video and subtitle.
     */
    private fun sideload(video: PhoneVideo, track: SubtitleTrack): MediaItem.SubtitleConfiguration {
        val cues = cuesFor(video, track)
        val offset = offsets[video.key, track.key]
        subsDir.mkdirs()
        val out = File(subsDir, "${(video.key + track.key).hashCode()}_$offset.vtt")
        out.writeText(Subtitles.toWebVtt(SubtitleSync.shift(cues, offset)))
        val id = if (track is SubtitleTrack.Embedded) SubtitleTrack.SHIFTED + track.key else track.key
        return MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(out))
            .setMimeType(MimeTypes.TEXT_VTT)
            .setId(id)
            .setLanguage(track.language)
            .setLabel(subtitleLabelFor(track))
            .build()
    }

    /** Unshifted cues of [track]; embedded ones are extracted with ffmpeg the first time (blocking). */
    private fun cuesFor(video: PhoneVideo, track: SubtitleTrack): List<Cue> {
        val key = video.key + "|" + track.key
        return synchronized(cueCache) { cueCache[key] } ?: subtitleLoader.cues(video.uri.path ?: "", track).also {
            synchronized(cueCache) { cueCache[key] = it }
        }
    }

    /** The chosen subtitle as a [SubtitleTrack], when it can be synced. */
    private fun chosenTrack(st: PhoneState): SubtitleTrack? {
        val key = st.subtitleKey ?: return null
        return options.firstOrNull { it.key == key } ?: embedded.map { SubtitleTrack.Embedded(it) }.firstOrNull { it.key == key }
    }

    /**
     * Cues of the chosen subtitle for the sync panel, or null when nothing syncable is chosen.
     * An embedded subtitle is copied out to a file first, so its timing can be shifted.
     */
    suspend fun syncCues(): List<Cue>? {
        val st = _state.value ?: return null
        val track = chosenTrack(st) ?: return null
        if (track is SubtitleTrack.Embedded && st.video.uri.scheme != "file") return null
        val cues = runCatching { withContext(Dispatchers.IO) { cuesFor(st.video, track) } }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        if (_state.value?.video != st.video) return null
        syncKey = track.key
        if (track is SubtitleTrack.Embedded && track.key !in shiftedEmbedded) {
            shiftedEmbedded = shiftedEmbedded + track.key
            reload(track.key)
        }
        return cues
    }

    /** Exact playback position, for the sync panel's "I just heard this line". */
    fun positionMs(): Long = _player.value?.currentPosition ?: 0L

    /** Sets the chosen subtitle's offset now; the player picks it up shortly after the last change. */
    fun setSubtitleOffset(offsetMs: Long) {
        val st = _state.value ?: return
        val key = syncKey ?: st.subtitleKey ?: return
        val clamped = SubtitleSync.clamp(offsetMs)
        offsets.set(st.video.key, key, clamped)
        _state.value = st.copy(subtitleOffsetMs = clamped)
        reloadJob?.cancel()
        reloadJob = scope.launch { delay(RELOAD_DELAY_MS); reload(key) }
    }

    /** Adds a downloaded subtitle to the open video and switches to it. */
    fun addSubtitle(track: SubtitleTrack) {
        if (_state.value == null) return
        options = options.filter { it.key != track.key } + track
        reload(track.key)
    }

    /** Re-prepares at the same second with fresh subtitle files, then selects [subtitleKey] again. */
    private fun reload(subtitleKey: String?) {
        val p = _player.value ?: return
        val st = _state.value ?: return
        val lang = (options + embedded.map { SubtitleTrack.Embedded(it) }).firstOrNull { it.key == subtitleKey }?.language
        pending = Pending(subtitleKey, lang, st.audio.firstOrNull { it.id == st.audioId }?.label)
        openJob?.cancel()
        openJob = scope.launch { load(st.video, null, null) }
    }

    private fun subtitleLabelFor(track: SubtitleTrack): String = when (track) {
        is SubtitleTrack.External -> languageName(track.language) ?: track.file.fileName.substringBeforeLast('.')
        is SubtitleTrack.Picked -> track.name.substringBeforeLast('.')
        is SubtitleTrack.Embedded -> track.stream.title ?: languageName(track.language) ?: context.getString(R.string.subtitle_embedded)
        is SubtitleTrack.Downloaded -> downloadedLabel(context, track)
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
        // A reload first reports no tracks; keep showing the current choice until the new ones arrive.
        if (tracks.groups.isEmpty() && pending != null && cur.subtitles.isNotEmpty()) return
        val map = LinkedHashMap<String, Pair<Tracks.Group, Int>>()
        val subs = ArrayList<TrackChoice>()
        val audio = ArrayList<TrackChoice>()
        val p = pending
        // Embedded subtitle groups, in file order, map onto the probed streams when the counts match.
        val embeddedGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && SubtitleTrack.sideloadedKey(it.getTrackFormat(0).id) == null }
        val streams = embedded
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
                        if (sideKey == null && key != null && key in shiftedEmbedded) continue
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
        val chosenKey = subs.firstOrNull { it.id == subtitleId }?.subtitleKey
        _state.value = cur.copy(
            subtitles = subs, audio = audio, subtitleId = subtitleId, audioId = audioId,
            subtitleOffsetMs = offsets[cur.video.key, chosenKey],
        )
        if (p != null && tracks.groups.isNotEmpty()) {
            pending = null
            val match = p.subtitleKey?.let { key ->
                subs.firstOrNull { it.subtitleKey == key }
                    ?: languageName(p.subtitleLanguage)?.let { lang ->
                        subs.firstOrNull { c -> trackMap[c.id]?.let { (g, i) -> languageName(g.getTrackFormat(i).language) } == lang }
                    }
            }
            select(C.TRACK_TYPE_TEXT, match?.id)
            p.audioLabel?.let { label -> audio.firstOrNull { it.label == label }?.let { selectAudio(it.id) } }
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
    fun selectSubtitle(id: String?) {
        if (id != _state.value?.subtitleId) { reloadJob?.cancel(); syncKey = null }
        select(C.TRACK_TYPE_TEXT, id)
    }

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
        _state.value = _state.value?.let { st ->
            if (type != C.TRACK_TYPE_TEXT) return@let st.copy(audioId = id)
            val chosen = target?.let { id }
            st.copy(subtitleId = chosen, subtitleOffsetMs = offsets[st.video.key, st.subtitles.firstOrNull { it.id == chosen }?.subtitleKey])
        }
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
        reloadJob?.cancel()
        tickJob?.cancel(); tickJob = null
        _player.value?.let { it.removeListener(listener); it.release() }
        _player.value = null
        _state.value = null
        trackMap = emptyMap()
        pending = null
        options = emptyList()
        embedded = emptyList()
        syncKey = null
        synchronized(cueCache) { cueCache.clear() }
        return last
    }

    private companion object {
        const val SKIP_MS = 10_000L
        /** Wait this long after the last offset change before reloading the subtitles. */
        const val RELOAD_DELAY_MS = 600L
        const val Format_NO_VALUE = androidx.media3.common.Format.NO_VALUE
    }
}
