package no.highres.streamtv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import no.highres.streamtv.R
import no.highres.streamtv.data.Episode
import no.highres.streamtv.data.Movie
import no.highres.streamtv.data.Playable
import no.highres.streamtv.playback.NowPlaying
import no.highres.streamtv.playback.Stage
import no.highres.streamtv.ui.clock
import no.highres.streamtv.ui.components.Artwork
import no.highres.streamtv.ui.components.RoundIconButton
import no.highres.streamtv.ui.components.SecondaryButton
import no.highres.streamtv.ui.components.artColors
import no.highres.streamtv.ui.components.glow
import no.highres.streamtv.ui.components.tap
import no.highres.streamtv.ui.hoursMinutes
import no.highres.streamtv.ui.theme.Icons
import no.highres.streamtv.ui.theme.Radius
import no.highres.streamtv.ui.theme.Space
import no.highres.streamtv.ui.theme.Theme
import no.highres.streamtv.ui.theme.Type

/** Title, poster and meta line shared by the player and the mini player. */
data class Display(val title: String, val posterTitle: String, val poster: String?, val meta: String)

@Composable
fun displayOf(item: Playable): Display {
    val ctx = LocalContext.current
    return when (item) {
        is Movie -> Display(item.title, item.title, item.artwork?.posterUrl, listOfNotNull(item.year?.toString(), item.file.durationMs.takeIf { it > 0 }?.let { ctx.hoursMinutes(it / 1000.0) }).joinToString(" · "))
        is Episode -> Display(
            stringResource(R.string.episode_code, item.season, item.number) + (item.episodeTitle?.let { " · $it" } ?: ""),
            item.show.displayTitle, item.show.artwork?.posterUrl, item.show.displayTitle,
        )
    }
}

@Composable
fun PlayerScreen(
    np: NowPlaying,
    subtitleName: String,
    onClose: () -> Unit,
    onTv: () -> Unit,
    onToggle: () -> Unit,
    onSkip: (Double) -> Unit,
    onSeek: (Double) -> Unit,
    onSubtitle: () -> Unit,
    onStop: () -> Unit,
    onSync: () -> Unit,
    onFindOnline: () -> Unit,
) {
    val c = Theme.colors
    val d = displayOf(np.item)
    val tint = artColors(d.posterTitle).first.copy(alpha = 0.5f)
    Column(
        Modifier.fillMaxSize().background(c.bg)
            .background(Brush.radialGradient(listOf(tint, c.bg), radius = 1400f, center = androidx.compose.ui.geometry.Offset(540f, 300f)))
            .statusBarsPadding().navigationBarsPadding().padding(start = Space.s6, end = Space.s6, top = Space.s5, bottom = Space.s8),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(Icons.ChevronDown, stringResource(R.string.close_player), onClose)
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.height(36.dp).clip(CircleShape).background(c.glass).border(1.dp, c.border, CircleShape)
                    .tap(onClick = onTv).padding(horizontal = Space.s3),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s2),
            ) {
                Icon(Icons.Tv, null, Modifier.size(16.dp), tint = c.text)
                val label = when (np.stage) {
                    Stage.PREPARING -> stringResource(R.string.preparing)
                    Stage.CONNECTING -> stringResource(R.string.connecting_to, np.tv.name)
                    Stage.PLAYING -> stringResource(R.string.playing_on, np.tv.name)
                }
                Text(label, style = Type.small.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = c.text)
            }
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(44.dp))
        }

        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val shape = RoundedCornerShape(Radius.xl)
            Artwork(
                d.poster, d.posterTitle,
                Modifier.width(220.dp).aspectRatio(2f / 3f).shadow(24.dp, shape, ambientColor = c.shadow, spotColor = c.shadow).clip(shape),
                titleStyle = Type.titleLg.copy(lineHeight = 26.sp), titlePadding = Space.s4,
            )
        }

        Column(Modifier.padding(bottom = Space.s4), verticalArrangement = Arrangement.spacedBy(Space.s1)) {
            Text(d.title, style = Type.title.copy(fontSize = 20.sp, lineHeight = 26.sp), color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(d.meta, style = Type.small, color = c.muted)
        }

        SeekBar(np.positionSec, np.durationSec, np.stage == Stage.PLAYING, onSeek, Modifier.padding(bottom = Space.s5))
        TransportRow(np.playing, onToggle, onSkip, Modifier.padding(bottom = Space.s7))

        Row(Modifier.padding(bottom = Space.s3), horizontalArrangement = Arrangement.spacedBy(Space.s3)) {
            SecondaryButton(stringResource(R.string.subtitle_button, subtitleName), Icons.Captions, onSubtitle, Modifier.weight(1f))
            SecondaryButton(stringResource(R.string.stop), Icons.Stop, onStop, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s3)) {
            if (np.subtitle != null) SecondaryButton(stringResource(R.string.sync_subtitles), Icons.Timing, onSync, Modifier.weight(1f))
            SecondaryButton(stringResource(R.string.find_online), Icons.Search, onFindOnline, Modifier.weight(1f))
        }
    }
}

/** Position slider with elapsed and remaining time; seeks when the finger lifts. Shared by both players. */
@Composable
fun SeekBar(positionSec: Double, durationSec: Double, enabled: Boolean, onSeek: (Double) -> Unit, modifier: Modifier = Modifier) {
    val c = Theme.colors
    var dragging by remember { mutableStateOf<Float?>(null) }
    val dur = durationSec.coerceAtLeast(1.0).toFloat()
    val label = stringResource(R.string.position_label)
    Column(modifier) {
        Slider(
            value = (dragging ?: positionSec.toFloat()).coerceIn(0f, dur),
            onValueChange = { dragging = it },
            onValueChangeFinished = { dragging?.let { onSeek(it.toDouble()) }; dragging = null },
            valueRange = 0f..dur,
            enabled = enabled,
            colors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent, inactiveTrackColor = c.border),
            modifier = Modifier.semantics { contentDescription = label },
        )
        val pos = (dragging?.toDouble() ?: positionSec)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(clock(pos), style = Type.mono, color = c.muted)
            Text("-" + clock(durationSec - pos), style = Type.mono, color = c.muted)
        }
    }
}

/** Back 10 s, play/pause, forward 10 s. Shared by both players. */
@Composable
fun TransportRow(playing: Boolean, onToggle: () -> Unit, onSkip: (Double) -> Unit, modifier: Modifier = Modifier) {
    val c = Theme.colors
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s8, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        SkipButton(Icons.Back10, stringResource(R.string.back_10)) { onSkip(-10.0) }
        val shape = CircleShape
        Box(
            Modifier.size(76.dp).glow(c.accent, shape).clip(shape).background(c.accent)
                .tap(label = stringResource(if (playing) R.string.pause else R.string.play), onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) { Icon(if (playing) Icons.Pause else Icons.Play, null, Modifier.size(30.dp), tint = c.onAccent) }
        SkipButton(Icons.Forward10, stringResource(R.string.forward_10)) { onSkip(10.0) }
    }
}

@Composable
private fun SkipButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(56.dp).clip(CircleShape).tap(label = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(30.dp), tint = Theme.colors.text)
        Text("10", style = Type.mono.copy(fontSize = 10.sp, lineHeight = 12.sp), color = Theme.colors.text)
    }
}

@Composable
fun MiniPlayer(np: NowPlaying, onOpen: () -> Unit, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val c = Theme.colors
    val d = displayOf(np.item)
    val shape = RoundedCornerShape(Radius.xl)
    Row(
        modifier.fillMaxWidth().shadow(16.dp, shape, ambientColor = c.shadow, spotColor = c.shadow).clip(shape).background(c.glass)
            .border(1.dp, c.border, shape).padding(Space.s2),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s3),
    ) {
        Row(Modifier.weight(1f).tap(onClick = onOpen), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s3)) {
            Artwork(d.poster, d.posterTitle, Modifier.size(44.dp).clip(RoundedCornerShape(Radius.md)))
            Column(Modifier.weight(1f)) {
                Text(d.title, style = Type.bodyStrong, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = when (np.stage) {
                    Stage.PREPARING -> stringResource(R.string.preparing)
                    Stage.CONNECTING -> stringResource(R.string.connecting_to, np.tv.name)
                    Stage.PLAYING -> stringResource(R.string.on_tv, np.tv.name) + " · " + clock(np.positionSec)
                }
                Text(sub, style = Type.caption, color = c.muted, maxLines = 1)
            }
        }
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(c.accent).tap(label = stringResource(if (np.playing) R.string.pause else R.string.play), onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) { Icon(if (np.playing) Icons.Pause else Icons.Play, null, Modifier.size(20.dp), tint = c.onAccent) }
    }
}
