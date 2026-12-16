package no.highres.streamtv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import no.highres.streamtv.R
import no.highres.streamtv.data.Episode
import no.highres.streamtv.data.Progress
import no.highres.streamtv.data.Show
import no.highres.streamtv.ui.components.Artwork
import no.highres.streamtv.ui.components.PrimaryButton
import no.highres.streamtv.ui.components.ProgressLine
import no.highres.streamtv.ui.components.RoundIconButton
import no.highres.streamtv.ui.components.tap
import no.highres.streamtv.ui.hoursMinutes
import no.highres.streamtv.ui.theme.Icons
import no.highres.streamtv.ui.theme.Space
import no.highres.streamtv.ui.theme.Theme
import no.highres.streamtv.ui.theme.Type

@Composable
fun SeriesScreen(
    show: Show,
    progress: Map<String, Progress>,
    next: Episode?,
    onBack: () -> Unit,
    onOpen: (Episode) -> Unit,
    bottomPadding: Dp,
) {
    val c = Theme.colors
    val ctx = LocalContext.current
    var season by rememberSaveable(show.key) { mutableIntStateOf(next?.season ?: show.seasons.firstOrNull() ?: 1) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomPadding + 24.dp)) {
        item {
            Box(Modifier.fillMaxWidth().height(260.dp)) {
                Artwork(show.artwork?.backdropUrl ?: show.artwork?.posterUrl, show.displayTitle, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to c.bg)))
                RoundIconButton(
                    Icons.ChevronLeft, stringResource(R.string.back), onBack,
                    background = Color(0x59000000), tint = Color.White,
                    modifier = Modifier.statusBarsPadding().padding(start = Space.s3, top = Space.s3),
                )
                Column(Modifier.align(Alignment.BottomStart).padding(horizontal = Space.s5, vertical = Space.s4), verticalArrangement = Arrangement.spacedBy(Space.s1)) {
                    Text(show.displayTitle, style = Type.titleLg, color = c.text)
                    val meta = listOfNotNull(show.artwork?.genre, (show.artwork?.year ?: show.year)?.toString()).joinToString(" · ")
                    if (meta.isNotEmpty()) Text(meta, style = Type.small, color = c.muted)
                }
            }
        }
        item {
            Column(Modifier.padding(start = Space.s5, end = Space.s5, top = Space.s4), verticalArrangement = Arrangement.spacedBy(Space.s4)) {
                if (next != null) {
                    val code = stringResource(R.string.episode_code, next.season, next.number)
                    val started = progress[next.id]?.isStarted == true
                    PrimaryButton(
                        stringResource(if (started) R.string.continue_episode else R.string.play_episode, code),
                        { onOpen(next) }, icon = Icons.Play,
                    )
                }
                if (show.seasons.size > 1) SeasonTabs(show.seasons, season) { season = it }
            }
        }
        items(show.episodesIn(season), key = { it.id }) { ep ->
            val p = progress[ep.id]
            Column(Modifier.padding(horizontal = Space.s5)) {
                Row(
                    Modifier.fillMaxWidth().tap(onClick = { onOpen(ep) }).padding(vertical = Space.s3),
                    horizontalArrangement = Arrangement.spacedBy(Space.s3),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("%02d".format(ep.number), style = Type.mono.copy(fontSize = Type.small.fontSize), color = c.muted, modifier = Modifier.width(32.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            ep.episodeTitle ?: stringResource(R.string.episode_code, ep.season, ep.number),
                            style = Type.bodyStrong, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.s2), verticalAlignment = Alignment.CenterVertically) {
                            if (ep.file.durationMs > 0) Text(ctx.hoursMinutes(ep.file.durationMs / 1000.0), style = Type.caption, color = c.muted)
                            when {
                                p?.finished == true -> Text(stringResource(R.string.watched), style = Type.caption, color = c.success)
                                p?.isStarted == true -> ProgressLine(p.fraction, Modifier.width(64.dp))
                            }
                        }
                    }
                    Icon(Icons.Play, null, Modifier.size(16.dp), tint = c.muted)
                }
                HorizontalDivider(color = c.border, thickness = 1.dp)
            }
        }
    }
}

@Composable
private fun SeasonTabs(seasons: List<Int>, selected: Int, onPick: (Int) -> Unit) {
    val c = Theme.colors
    Row(
        Modifier.horizontalScroll(rememberScrollState()).clip(CircleShape).background(c.surface).border(1.dp, c.border, CircleShape).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        seasons.forEach { n ->
            val on = n == selected
            Box(
                Modifier.height(36.dp).clip(CircleShape).background(if (on) c.accent else Color.Transparent)
                    .semantics { this.selected = on }
                    .tap(role = Role.Tab, onClick = { onPick(n) }).padding(horizontal = Space.s4),
                contentAlignment = Alignment.Center,
            ) { Text(stringResource(R.string.season_tab, n), style = Type.bodyStrong, color = if (on) c.onAccent else c.text) }
        }
    }
}
