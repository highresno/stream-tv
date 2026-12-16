package no.highres.streamtv.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import kotlinx.coroutines.delay
import no.highres.streamtv.R
import no.highres.streamtv.data.SubtitleSize
import no.highres.streamtv.playback.PhoneState
import no.highres.streamtv.ui.SyncSession
import no.highres.streamtv.ui.UpNext
import no.highres.streamtv.ui.components.SyncPanel
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import no.highres.streamtv.ui.theme.Radius
import no.highres.streamtv.ui.components.RoundIconButton
import no.highres.streamtv.ui.components.UpNextCard
import no.highres.streamtv.ui.theme.DarkColors
import no.highres.streamtv.ui.theme.Icons
import no.highres.streamtv.ui.theme.LocalColors
import no.highres.streamtv.ui.theme.Motion
import no.highres.streamtv.ui.theme.Space
import no.highres.streamtv.ui.theme.Theme
import no.highres.streamtv.ui.theme.Type

/** What the phone player can ask for. */
class PhonePlayerActions(
    val onClose: () -> Unit,
    val onToggle: () -> Unit,
    val onSkip: (Double) -> Unit,
    val onSeek: (Double) -> Unit,
    val onSubtitle: (String?) -> Unit,
    val onAudio: (String) -> Unit,
    val onSubtitleSize: (SubtitleSize) -> Unit,
    val onContinueOnTv: () -> Unit,
    val onPlayNext: () -> Unit,
    val onCancelNext: () -> Unit,
    val onSync: () -> Unit,
    val onFindOnline: () -> Unit,
    val onSyncOffset: (Long) -> Unit,
    val onSyncDone: () -> Unit,
    val syncPositionMs: () -> Long,
)

/** Full-screen video on the phone. Always dark, since it sits on video. */
@Composable
fun PhonePlayerScreen(
    st: PhoneState,
    player: Player?,
    inPip: Boolean,
    subtitleSize: SubtitleSize,
    upNext: UpNext?,
    sync: SyncSession?,
    actions: PhonePlayerActions,
) {
    CompositionLocalProvider(LocalColors provides DarkColors) {
        FullscreenEffect(keepScreenOn = st.playing)
        BackHandler(onBack = actions.onClose)
        Box(Modifier.fillMaxSize().background(Theme.colors.video)) {
            VideoSurface(player, subtitleSize)
            if (!inPip) Overlay(st, subtitleSize, upNext, actions)
            if (!inPip && sync != null) {
                // At the top, so the subtitles at the bottom stay visible while you adjust.
                val shape = RoundedCornerShape(Radius.xl)
                SyncPanel(
                    sync.cues, st.subtitleOffsetMs, actions.syncPositionMs, actions.onSyncOffset, actions.onSyncDone,
                    Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(Space.s3)
                        .widthIn(max = 520.dp).clip(shape).background(Theme.colors.glass).padding(Space.s4),
                )
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoSurface(player: Player?, subtitleSize: SubtitleSize) {
    val bg = Theme.colors.video.toArgb()
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                setShutterBackgroundColor(bg)
                setBackgroundColor(bg)
                setKeepContentOnPlayerReset(true)
                subtitleView?.setUserDefaultStyle()
            }
        },
        update = { v ->
            v.player = player
            v.subtitleView?.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * subtitleSize.scale)
        },
        onRelease = { it.player = null },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun BoxScope.Overlay(st: PhoneState, subtitleSize: SubtitleSize, upNext: UpNext?, a: PhonePlayerActions) {
    val c = Theme.colors
    var controls by remember { mutableStateOf(true) }
    var menu by remember { mutableStateOf(false) }
    var touched by remember { mutableLongStateOf(0L) }
    var flash by remember { mutableIntStateOf(0) }
    var flashKey by remember { mutableIntStateOf(0) }
    val skip by rememberUpdatedState(a.onSkip)
    fun poke() { touched = System.nanoTime() }

    LaunchedEffect(controls, st.playing, touched, menu) {
        if (controls && st.playing && !menu) { delay(HIDE_AFTER_MS); controls = false }
    }
    LaunchedEffect(flashKey) { if (flash != 0) { delay(FLASH_MS); flash = 0 } }

    // Tap shows or hides the controls; double tap on a side skips 10 seconds.
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            detectTapGestures(
                onTap = { controls = !controls; poke() },
                onDoubleTap = { o ->
                    val dir = if (o.x < size.width / 2) -1 else 1
                    skip(SKIP_SEC * dir)
                    flash = dir
                    flashKey++
                },
            )
        },
    )

    if (flash != 0) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(0.5f).align(if (flash < 0) Alignment.CenterStart else Alignment.CenterEnd), contentAlignment = Alignment.Center) {
            Text(if (flash < 0) "-10" else "+10", style = Type.titleLg, color = c.text)
        }
    }

    if (st.buffering && !controls) CircularProgressIndicator(Modifier.align(Alignment.Center).size(40.dp), color = c.accent)

    AnimatedVisibility(controls, enter = fadeIn(tween(Motion.STANDARD)), exit = fadeOut(tween(Motion.STANDARD))) {
        Box(Modifier.fillMaxSize().background(c.scrim).windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = Space.s5, vertical = Space.s3)) {
            Row(Modifier.fillMaxWidth().align(Alignment.TopCenter), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
                RoundIconButton(Icons.ChevronLeft, stringResource(R.string.close_player), a.onClose)
                Column(Modifier.weight(1f)) {
                    val item = st.video.item
                    val d = item?.let { displayOf(it) }
                    Text(d?.title ?: st.video.title, style = Type.title, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (d != null && d.meta.isNotEmpty()) Text(d.meta, style = Type.small, color = c.muted, maxLines = 1)
                }
                if (st.video.item != null) RoundIconButton(Icons.Tv, stringResource(R.string.continue_on_tv), { poke(); a.onContinueOnTv() })
                RoundIconButton(Icons.Captions, stringResource(R.string.player_menu), { poke(); menu = true; controls = false })
            }
            TransportRow(st.playing, { poke(); a.onToggle() }, { poke(); a.onSkip(it) }, Modifier.align(Alignment.Center))
            SeekBar(st.positionSec, st.durationSec, st.durationSec > 0, { poke(); a.onSeek(it) }, Modifier.align(Alignment.BottomCenter))
        }
    }

    upNext?.takeIf { !it.onTv }?.let { u ->
        UpNextCard(
            u, a.onPlayNext, a.onCancelNext,
            Modifier.align(Alignment.BottomEnd).windowInsetsPadding(WindowInsets.safeDrawing).padding(Space.s5),
        )
    }

    // A small popover over the playing video, without a dark scrim, so subtitle changes show live.
    if (menu) {
        BackHandler { menu = false }
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { menu = false } })
    }
    AnimatedVisibility(
        menu, modifier = Modifier.align(Alignment.TopEnd),
        enter = fadeIn(tween(Motion.STANDARD)), exit = fadeOut(tween(Motion.MICRO)),
    ) {
        val shape = RoundedCornerShape(Radius.xl)
        Column(
            Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(Space.s3).widthIn(max = 340.dp).heightIn(max = 420.dp)
                .clip(shape).background(Theme.colors.glass).verticalScroll(rememberScrollState()).padding(Space.s4),
            verticalArrangement = Arrangement.spacedBy(Space.s4),
        ) {
        PlayerMenuContent(
            st, subtitleSize, a.onSubtitle, a.onAudio, a.onSubtitleSize,
            onSync = { menu = false; controls = false; a.onSync() },
            onFindOnline = { menu = false; a.onFindOnline() },
        )
        }
    }
}

/** Landscape, no system bars and the screen kept on while the player is open. */
@Composable
private fun FullscreenEffect(keepScreenOn: Boolean) {
    val view = LocalView.current
    val activity = LocalContext.current as? Activity
    DisposableEffect(activity) {
        val window = activity?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            bars?.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    DisposableEffect(keepScreenOn) {
        view.keepScreenOn = keepScreenOn
        onDispose { view.keepScreenOn = false }
    }
}

private const val HIDE_AFTER_MS = 3500L
private const val FLASH_MS = 600L
private const val SKIP_SEC = 10.0
