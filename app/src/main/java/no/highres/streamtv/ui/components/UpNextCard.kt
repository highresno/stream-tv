package no.highres.streamtv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import no.highres.streamtv.R
import no.highres.streamtv.ui.UpNext
import no.highres.streamtv.ui.theme.Icons
import no.highres.streamtv.ui.theme.Radius
import no.highres.streamtv.ui.theme.Space
import no.highres.streamtv.ui.theme.Theme
import no.highres.streamtv.ui.theme.Type

/** "Next episode in 10 s" with play now and cancel. Used by the phone player and after the TV finishes. */
@Composable
fun UpNextCard(upNext: UpNext, onPlay: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val c = Theme.colors
    val ep = upNext.episode
    val shape = RoundedCornerShape(Radius.xl)
    Column(
        modifier.widthIn(max = 360.dp).shadow(16.dp, shape, ambientColor = c.shadow, spotColor = c.shadow).clip(shape)
            .background(c.glass).border(1.dp, c.border, shape).padding(Space.s4),
        verticalArrangement = Arrangement.spacedBy(Space.s3),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.up_next, upNext.secondsLeft), style = Type.caption, color = c.muted)
            val title = stringResource(R.string.episode_code, ep.season, ep.number) + (ep.episodeTitle?.let { " · $it" } ?: "")
            Text(title, style = Type.bodyStrong, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(ep.show.displayTitle, style = Type.caption, color = c.muted, maxLines = 1)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s2), verticalAlignment = Alignment.CenterVertically) {
            SecondaryButton(stringResource(R.string.up_next_cancel), null, onCancel, Modifier.weight(1f))
            PrimaryButton(stringResource(R.string.up_next_play), onPlay, Modifier.weight(1f), icon = Icons.Play)
        }
    }
}
