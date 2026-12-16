package no.highres.streamtv.playback

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import no.highres.streamtv.MainActivity
import no.highres.streamtv.R
import no.highres.streamtv.StreamTvApp
import no.highres.streamtv.data.Episode
import no.highres.streamtv.data.Movie

/**
 * Media session for the notification, lock screen and headset buttons. The "player" is a mirror of
 * [PlaybackController]: commands go to the TV, state comes back from it.
 */
@UnstableApi
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        val controller = StreamTvApp.instance.playback
        val player = RemotePlayer(controller)
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player).setSessionActivity(open).build()
        scope.launch { controller.state.collect { player.refresh() } }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (StreamTvApp.instance.playback.state.value == null) stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }
}

@UnstableApi
private class RemotePlayer(private val controller: PlaybackController) : SimpleBasePlayer(Looper.getMainLooper()) {
    fun refresh() = invalidateState()

    override fun getState(): State {
        val np = controller.state.value
        val commands = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE, Player.COMMAND_STOP, Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_METADATA,
                Player.COMMAND_GET_TIMELINE,
            ).build()
        val b = State.Builder().setAvailableCommands(commands).setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000)
        if (np == null) return b.setPlaybackState(Player.STATE_IDLE).setPlaylist(emptyList()).build()
        val (title, artwork) = when (val item = np.item) {
            is Movie -> item.title to item.artwork?.posterUrl
            is Episode -> "${item.show.displayTitle} · S${item.season} E${item.number}" to item.show.artwork?.posterUrl
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(StreamTvApp.instance.getString(R.string.on_tv, np.tv.name))
            .apply { artwork?.let { setArtworkUri(Uri.parse(it)) } }
            .build()
        val item = MediaItemData.Builder(np.item.id)
            .setMediaItem(MediaItem.Builder().setMediaId(np.item.id).setMediaMetadata(metadata).build())
            .setMediaMetadata(metadata)
            .setDurationUs((np.durationSec * 1_000_000).toLong().coerceAtLeast(1))
            .setIsSeekable(true)
            .build()
        return b.setPlaylist(listOf(item))
            .setCurrentMediaItemIndex(0)
            .setPlaybackState(if (np.stage == Stage.PLAYING) Player.STATE_READY else Player.STATE_BUFFERING)
            .setPlayWhenReady(np.playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setContentPositionMs((np.positionSec * 1000).toLong())
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        controller.setPlaying(playWhenReady)
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val cur = controller.state.value ?: return Futures.immediateVoidFuture()
        when (seekCommand) {
            Player.COMMAND_SEEK_BACK -> controller.skip(-10.0)
            Player.COMMAND_SEEK_FORWARD -> controller.skip(10.0)
            else -> if (positionMs >= 0) controller.seekTo(positionMs / 1000.0) else controller.seekTo(cur.positionSec)
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        controller.stop()
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()
}
