package no.highres.streamtv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import no.highres.streamtv.R
import no.highres.streamtv.data.Episode
import no.highres.streamtv.data.Library
import no.highres.streamtv.data.Movie
import no.highres.streamtv.data.Playable
import no.highres.streamtv.data.Progress
import no.highres.streamtv.data.Show
import no.highres.streamtv.ui.components.Artwork
import no.highres.streamtv.ui.components.ProgressLine
import no.highres.streamtv.ui.components.bleed
import no.highres.streamtv.ui.components.RoundIconButton
import no.highres.streamtv.ui.components.tap
import no.highres.streamtv.ui.hoursMinutes
import no.highres.streamtv.ui.theme.Icons
import no.highres.streamtv.ui.theme.Radius
import no.highres.streamtv.ui.theme.Space
import no.highres.streamtv.ui.theme.Theme
import no.highres.streamtv.ui.theme.Type

@Composable
fun LibraryScreen(
    library: Library,
    progress: Map<String, Progress>,
    tvLabel: String?,
    onPhone: Boolean,
    tvReady: Boolean,
    nextEpisode: (Show) -> Episode?,
    onTv: () -> Unit,
    onRefresh: () -> Unit,
    onLink: () -> Unit,
    onOpen: (Playable) -> Unit,
    onShow: (Show) -> Unit,
    bottomPadding: androidx.compose.ui.unit.Dp,
    corner: @Composable () -> Unit,
) {
    val c = Theme.colors
    val continueItems = continueWatching(library, progress)
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = Space.s5, end = Space.s5, top = Space.s2, bottom = bottomPadding + 24.dp),
        horizontalArrangement = Arrangement.spacedBy(Space.s3),
        verticalArrangement = Arrangement.spacedBy(Space.s4),
    ) {
        item(span = { GridItemSpan(3) }) {
            Header(tvLabel ?: stringResource(R.string.pick_tv), onPhone, tvReady, onTv, onRefresh, onLink, corner)
        }
        if (continueItems.isNotEmpty()) {
            item(span = { GridItemSpan(3) }) {
                Column(Modifier.padding(bottom = Space.s3)) {
                    SectionTitle(stringResource(R.string.section_continue))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(Space.s3),
                        contentPadding = PaddingValues(horizontal = Space.s5),
                        modifier = Modifier.bleed(Space.s5),
                    ) {
                        items(continueItems, key = { it.first.id }) { (item, p) -> ContinueCard(item, p) { onOpen(item) } }
                    }
                }
            }
        }
        if (library.shows.isNotEmpty()) {
            item(span = { GridItemSpan(3) }) { SectionTitle(stringResource(R.string.section_series)) }
            items(library.shows, key = { "show:" + it.key }, span = { GridItemSpan(3) }) { show ->
                ShowRow(show, nextEpisode(show)) { onShow(show) }
            }
            item(span = { GridItemSpan(3) }) { Spacer(Modifier.height(Space.s3)) }
        }
        if (library.movies.isNotEmpty()) {
            item(span = { GridItemSpan(3) }) { SectionTitle(stringResource(R.string.section_movies)) }
            items(library.movies, key = { it.id }) { m -> MovieTile(m) { onOpen(m) } }
        }
        if (!library.loading && library.movies.isEmpty() && library.shows.isEmpty()) {
            item(span = { GridItemSpan(3) }) {
                Column(Modifier.padding(top = 64.dp), verticalArrangement = Arrangement.spacedBy(Space.s2)) {
                    Text(stringResource(R.string.empty_title), style = Type.title, color = c.text)
                    Text(stringResource(R.string.empty_body), style = Type.body, color = c.muted)
                }
            }
        }
    }
}

/** Started, unfinished items, newest first; one per show. */
private fun continueWatching(library: Library, progress: Map<String, Progress>): List<Pair<Playable, Progress>> {
    val all = library.movies + library.shows.flatMap { it.episodes }
    return all.mapNotNull { item -> progress[item.id]?.takeIf { it.isStarted }?.let { item to it } }
        .sortedByDescending { it.second.updatedAt }
        .distinctBy { (item, _) -> if (item is Episode) "show:" + item.show.key else item.id }
        .take(10)
}

@Composable
private fun Header(tvLabel: String, onPhone: Boolean, tvReady: Boolean, onTv: () -> Unit, onRefresh: () -> Unit, onLink: () -> Unit, corner: @Composable () -> Unit) {
    val c = Theme.colors
    Row(
        Modifier.fillMaxWidth().padding(top = Space.s2, bottom = Space.s3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.s2),
    ) {
        Text(stringResource(R.string.app_name), style = Type.titleLg, color = c.text, modifier = Modifier.weight(1f))
        RoundIconButton(Icons.Link, stringResource(R.string.play_link), onLink, iconSize = 18.dp, tint = c.muted)
        RoundIconButton(Icons.FolderSync, stringResource(R.string.refresh), onRefresh, iconSize = 18.dp, tint = c.muted)
        val shape = CircleShape
        Row(
            Modifier.height(40.dp).clip(shape).background(c.surface).border(1.dp, c.border, shape)
                .tap(label = stringResource(R.string.pick_tv), onClick = onTv).padding(start = 12.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s2),
        ) {
            Icon(if (onPhone) Icons.Phone else Icons.Tv, null, Modifier.size(18.dp), tint = c.text)
            Text(tvLabel, style = Type.bodyStrong, color = c.text, maxLines = 1)
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (tvReady) c.success else c.control))
        }
        corner()
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = Type.heading, color = Theme.colors.text, modifier = Modifier.padding(bottom = Space.s3))
}

@Composable
private fun ContinueCard(item: Playable, p: Progress, onClick: () -> Unit) {
    val c = Theme.colors
    val ctx = LocalContext.current
    val (title, sub, art) = when (item) {
        is Movie -> Triple(item.title, item.year?.toString() ?: "", item.artwork?.backdropUrl ?: item.artwork?.posterUrl)
        is Episode -> Triple(
            item.show.displayTitle,
            stringResource(R.string.episode_code, item.season, item.number) + (item.episodeTitle?.let { " · $it" } ?: ""),
            item.show.artwork?.backdropUrl ?: item.show.artwork?.posterUrl,
        )
    }
    Column(Modifier.width(232.dp).tap(onClick = onClick), verticalArrangement = Arrangement.spacedBy(Space.s2)) {
        Box(Modifier.size(232.dp, 130.dp).clip(RoundedCornerShape(Radius.lg))) {
            Artwork(art, title, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000)))))
            Text(
                title, style = Type.title, color = c.onArt, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 14.dp, end = 14.dp, bottom = 18.dp),
            )
            ProgressLine(p.fraction, Modifier.align(Alignment.BottomStart).fillMaxWidth(), track = Color(0x2EFFFFFF), height = 4.dp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(sub, style = Type.small, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(stringResource(R.string.time_left, ctx.hoursMinutes(p.durationSec - p.positionSec)), style = Type.small, color = c.muted)
        }
    }
}

@Composable
private fun ShowRow(show: Show, next: Episode?, onClick: () -> Unit) {
    val c = Theme.colors
    val shape = RoundedCornerShape(Radius.lg)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(c.surface).border(1.dp, c.border, shape).tap(onClick = onClick).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(
            show.artwork?.posterUrl, show.displayTitle,
            Modifier.size(64.dp, 96.dp).clip(RoundedCornerShape(Radius.md)),
            titleStyle = Type.caption.copy(fontSize = 12.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.s1)) {
            Text(show.displayTitle, style = Type.heading, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(
                    R.string.series_counts,
                    pluralStringResource(R.plurals.seasons, show.seasons.size, show.seasons.size),
                    pluralStringResource(R.plurals.episodes, show.episodes.size, show.episodes.size),
                ),
                style = Type.small, color = c.muted,
            )
            if (next != null) {
                Text(
                    stringResource(R.string.series_next, stringResource(R.string.episode_code, next.season, next.number)),
                    style = Type.small.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = c.accent,
                )
            }
        }
        Icon(Icons.ChevronRight, null, Modifier.size(20.dp), tint = c.muted)
    }
}

@Composable
private fun MovieTile(movie: Movie, onClick: () -> Unit) {
    val c = Theme.colors
    Column(Modifier.tap(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(Radius.md))) {
            Artwork(movie.artwork?.posterUrl, movie.title, Modifier.fillMaxSize(), titleStyle = Type.small.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
            if (movie.file.subtitleFiles.isNotEmpty()) {
                Text(
                    stringResource(R.string.badge_subtitles), style = Type.mono.copy(fontSize = 10.sp, lineHeight = 14.sp), color = Color.White,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(Radius.sm)).background(Color(0x8C000000)).padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
        Text(movie.year?.toString() ?: movie.title, style = Type.caption, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
