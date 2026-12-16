package no.highres.streamtv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import no.highres.streamtv.R
import no.highres.streamtv.data.SubtitleSize
import no.highres.streamtv.playback.PhoneState
import no.highres.streamtv.playback.TrackChoice
import no.highres.streamtv.ui.components.tap
import no.highres.streamtv.ui.theme.Icons
import no.highres.streamtv.ui.theme.Radius
import no.highres.streamtv.ui.theme.Space
import no.highres.streamtv.ui.theme.Theme
import no.highres.streamtv.ui.theme.Type

/** The phone player's menu: subtitle track, subtitle size and audio track. */
@Composable
fun PlayerMenuContent(
    st: PhoneState,
    size: SubtitleSize,
    onSubtitle: (String?) -> Unit,
    onAudio: (String) -> Unit,
    onSize: (SubtitleSize) -> Unit,
    onSync: () -> Unit,
    onFindOnline: () -> Unit,
) {
    MenuSection(stringResource(R.string.subtitles)) {
        st.subtitles.forEach { t -> OptionRow(t.label, null, st.subtitleId == t.id) { onSubtitle(t.id) } }
        OptionRow(stringResource(R.string.subtitles_off), null, st.subtitleId == null) { onSubtitle(null) }
        if (st.subtitleId != null) ActionRow(Icons.Timing, stringResource(R.string.sync_subtitles), onSync)
        ActionRow(Icons.Search, stringResource(R.string.find_online), onFindOnline, divider = false)
    }
    SizePicker(size, onSize)
    if (st.audio.isNotEmpty()) {
        MenuSection(stringResource(R.string.audio)) {
            st.audio.forEach { t: TrackChoice -> OptionRow(t.label, null, st.audioId == t.id) { onAudio(t.id) } }
        }
    }
}

@Composable
private fun MenuSection(title: String, rows: @Composable () -> Unit) {
    val c = Theme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = Type.small.copy(fontWeight = FontWeight.SemiBold), color = c.muted)
        val shape = RoundedCornerShape(Radius.lg)
        Column(Modifier.fillMaxWidth().clip(shape).background(c.surface).border(1.dp, c.border, shape)) { rows() }
    }
}

@Composable
private fun SizePicker(size: SubtitleSize, onSize: (SubtitleSize) -> Unit) {
    val c = Theme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.subtitle_size), style = Type.small.copy(fontWeight = FontWeight.SemiBold), color = c.muted)
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
            SubtitleSize.entries.forEach { s ->
                val selected = s == size
                val shape = RoundedCornerShape(Radius.md)
                val label = stringResource(
                    when (s) { SubtitleSize.SMALL -> R.string.size_small; SubtitleSize.MEDIUM -> R.string.size_medium; SubtitleSize.LARGE -> R.string.size_large },
                )
                Box(
                    Modifier.weight(1f).height(44.dp).clip(shape).background(if (selected) c.accent else c.surface)
                        .border(1.dp, if (selected) c.accent else c.border, shape)
                        .tap(role = Role.RadioButton, onClick = { onSize(s) }),
                    contentAlignment = Alignment.Center,
                ) { Text(label, style = Type.bodyStrong, color = if (selected) c.onAccent else c.text) }
            }
        }
    }
}
