package no.highres.streamtv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import no.highres.streamtv.R
import no.highres.streamtv.core.airplay.AirPlayReceiver
import no.highres.streamtv.core.stream.AudioAction
import no.highres.streamtv.core.stream.DeliveryMode
import no.highres.streamtv.data.Episode
import no.highres.streamtv.data.Movie
import no.highres.streamtv.playback.SubtitleTrack
import no.highres.streamtv.ui.FilmSheet
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import no.highres.streamtv.ui.components.SecondaryButton
import no.highres.streamtv.playback.PlaybackProblem
import no.highres.streamtv.ui.PairPhase
import no.highres.streamtv.ui.PairState
import no.highres.streamtv.ui.clock
import no.highres.streamtv.ui.components.Artwork
import no.highres.streamtv.ui.components.PrimaryButton
import no.highres.streamtv.ui.components.glow
import no.highres.streamtv.ui.components.tap
import no.highres.streamtv.ui.theme.Icons
import no.highres.streamtv.ui.theme.Radius
import no.highres.streamtv.ui.theme.Space
import no.highres.streamtv.ui.theme.Theme
import no.highres.streamtv.ui.theme.Type

@Composable
fun FilmSheetContent(
    sheet: FilmSheet,
    tvName: String?,
    onPhone: Boolean,
    resumeAt: Double,
    subtitleLabel: (SubtitleTrack) -> String,
    onSubtitle: (String?) -> Unit,
    onPickFile: () -> Unit,
    onFindOnline: () -> Unit,
    onPlay: (fromStart: Boolean) -> Unit,
) {
    val c = Theme.colors
    val item = sheet.item
    val (title, meta, overview, poster) = when (item) {
        is Movie -> listOf(item.title, listOfNotNull(item.year?.toString(), item.artwork?.genre).joinToString(" · "), item.artwork?.overview, item.artwork?.posterUrl)
        is Episode -> listOf(
            stringResource(R.string.episode_code, item.season, item.number) + (item.episodeTitle?.let { " · $it" } ?: ""),
            item.show.displayTitle, null, item.show.artwork?.posterUrl,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Artwork(poster, title ?: "", Modifier.size(84.dp, 126.dp).clip(RoundedCornerShape(Radius.md)))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title ?: "", style = Type.title, color = c.text)
            if (!meta.isNullOrEmpty()) Text(meta, style = Type.small, color = c.muted)
            if (!overview.isNullOrEmpty()) Text(overview, style = Type.small, color = c.muted, maxLines = 5)
        }
    }

    val d = sheet.description
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.subtitles), style = Type.small.copy(fontWeight = FontWeight.SemiBold), color = c.muted)
        val shape = RoundedCornerShape(Radius.lg)
        Column(Modifier.fillMaxWidth().clip(shape).background(c.surface).border(1.dp, c.border, shape)) {
            sheet.tracks.forEach { t ->
                val note = when (t) {
                    is SubtitleTrack.External -> stringResource(R.string.subtitle_found_auto, t.file.fileName)
                    is SubtitleTrack.Embedded -> stringResource(R.string.subtitle_embedded)
                    is SubtitleTrack.Picked -> stringResource(R.string.subtitle_picked)
                    is SubtitleTrack.Downloaded -> stringResource(R.string.subtitle_online_note)
                }
                OptionRow(subtitleLabel(t), note, sheet.subtitleKey == t.key) { onSubtitle(t.key) }
            }
            repeat(d?.imageSubtitleCount ?: 0) {
                OptionRow(stringResource(R.string.subtitles), stringResource(R.string.subtitle_image_unsupported), false, enabled = false) {}
            }
            val offNote = if (sheet.tracks.isEmpty()) R.string.subtitles_off_note_none else R.string.subtitles_off_note
            OptionRow(stringResource(R.string.subtitles_off), stringResource(offNote), sheet.subtitleKey == null) { onSubtitle(null) }
            ActionRow(Icons.Search, stringResource(R.string.find_online), onFindOnline)
            ActionRow(Icons.FilePlus, stringResource(R.string.pick_srt), onPickFile, divider = false)
        }
    }

    val info = d?.info
    val plan = d?.plan?.let { p -> if (sheet.selected != null && p.mode == DeliveryMode.DIRECT) p.copy(mode = DeliveryMode.REMUX) else p }
    // The phone player decodes what the TV can't, so only the TV path can be unsupported.
    val unsupported = !onPhone && d != null && (plan == null || plan.mode == DeliveryMode.UNSUPPORTED)
    val modeText = when {
        d == null -> stringResource(R.string.mode_checking)
        onPhone -> stringResource(R.string.mode_phone)
        unsupported -> stringResource(R.string.mode_unsupported)
        plan!!.mode == DeliveryMode.DIRECT -> stringResource(R.string.mode_direct)
        plan.audioAction != AudioAction.COPY -> stringResource(R.string.mode_remux_audio)
        else -> stringResource(R.string.mode_remux)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s2), verticalAlignment = Alignment.CenterVertically) {
        if (info != null) {
            val v = info.video
            val a = info.audio.firstOrNull { it.isDefault } ?: info.audio.firstOrNull()
            val fmt = listOfNotNull(
                item.file.fileName.substringAfterLast('.').uppercase(),
                v?.let { codecName(it.codec) + if (it.tenBit) " 10-bit" else "" },
                a?.let { codecName(it.codec) },
            ).joinToString(" · ")
            Text(fmt, style = Type.mono.copy(fontSize = 11.sp), color = c.muted)
            Text("·", style = Type.mono.copy(fontSize = 11.sp), color = c.muted)
        }
        Text(modeText, style = Type.mono.copy(fontSize = 11.sp), color = if (unsupported) c.warning else c.muted)
    }

    val where = tvName.takeUnless { onPhone }
    val cta = when {
        unsupported -> stringResource(R.string.cta_unsupported)
        resumeAt > 0 && where != null -> stringResource(R.string.cta_resume_on, clock(resumeAt), where)
        resumeAt > 0 -> stringResource(R.string.cta_resume, clock(resumeAt))
        where != null -> stringResource(R.string.cta_play_on, where)
        else -> stringResource(R.string.cta_play)
    }
    Column(verticalArrangement = Arrangement.spacedBy(Space.s2)) {
        PrimaryButton(cta, { onPlay(false) }, icon = Icons.Play, enabled = !unsupported, lit = true)
        if (resumeAt > 0 && !unsupported) {
            Text(
                stringResource(R.string.cta_from_start), style = Type.bodyStrong, color = c.accent, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().tap(onClick = { onPlay(true) }).padding(vertical = Space.s3),
            )
        }
    }
}

private fun codecName(codec: String) = when (codec) {
    "h264" -> "H.264"; "hevc" -> "HEVC"; "eac3" -> "E-AC-3"; "ac3" -> "AC-3"; "aac" -> "AAC"; "dts" -> "DTS"; "truehd" -> "TrueHD"
    else -> codec.uppercase()
}

/** Accent row with an icon that starts an action (pick a file, search online, sync) inside a list. */
@Composable
fun ActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit, divider: Boolean = true) {
    val c = Theme.colors
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).tap(onClick = onClick).padding(horizontal = 14.dp, vertical = Space.s2),
            horizontalArrangement = Arrangement.spacedBy(Space.s3), verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.size(20.dp), tint = c.accent)
            Text(label, style = Type.bodyStrong, color = c.accent)
        }
        if (divider) HorizontalDivider(color = c.border, thickness = 1.dp)
    }
}

/** Radio row with a label and a note; the standard choice row in sheets and menus. */
@Composable
fun OptionRow(label: String, note: String?, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val c = Theme.colors
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).alpha(if (enabled) 1f else 0.5f)
                .tap(enabled = enabled, role = Role.RadioButton, onClick = onClick).padding(horizontal = 14.dp, vertical = Space.s2),
            horizontalArrangement = Arrangement.spacedBy(Space.s3), verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(20.dp).clip(CircleShape).border(1.5.dp, if (selected) c.accent else c.control, CircleShape),
                contentAlignment = Alignment.Center,
            ) { if (selected) Box(Modifier.size(10.dp).clip(CircleShape).background(c.accent)) }
            Column(Modifier.weight(1f)) {
                Text(label, style = Type.bodyStrong, color = c.text)
                if (note != null) Text(note, style = Type.caption, color = c.muted)
            }
        }
        HorizontalDivider(color = c.border, thickness = 1.dp)
    }
}

@Composable
fun TvSheetContent(
    tvs: List<AirPlayReceiver>,
    selectedId: String?,
    isPaired: (AirPlayReceiver) -> Boolean,
    onPick: (AirPlayReceiver) -> Unit,
    onPickPhone: () -> Unit,
    showPhone: Boolean = true,
) {
    val c = Theme.colors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(R.string.pick_target), style = Type.title, color = c.text)
        Text(stringResource(R.string.pick_tv_hint), style = Type.small, color = c.muted)
    }
    Column(verticalArrangement = Arrangement.spacedBy(Space.s2)) {
        if (showPhone) {
            val active = selectedId == null
            TargetRow(
                Icons.Phone, stringResource(R.string.this_phone), stringResource(R.string.kind_phone),
                stringResource(if (active) R.string.status_connected else R.string.status_ready), active, onPickPhone,
            )
        }
        tvs.forEach { tv ->
            val active = tv.id == selectedId
            val status = when { active -> R.string.status_connected; isPaired(tv) -> R.string.status_ready; else -> R.string.status_needs_code }
            TargetRow(
                Icons.Tv, tv.name, stringResource(if (tv.isAppleTv) R.string.kind_airplay else R.string.kind_airplay_other),
                stringResource(status), active,
            ) { onPick(tv) }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s2), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).alpha(0.7f).clip(CircleShape).background(c.accent))
        Text(stringResource(R.string.searching_tvs), style = Type.caption, color = c.muted)
    }
}

/** One place to play (this phone or a TV) in the picker. */
@Composable
private fun TargetRow(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, kind: String, status: String, active: Boolean, onClick: () -> Unit) {
    val c = Theme.colors
    val shape = RoundedCornerShape(Radius.lg)
    Row(
        Modifier.fillMaxWidth().then(if (active) Modifier.glow(c.accent, shape) else Modifier)
            .clip(shape).background(c.surface).border(1.dp, if (active) c.accent else c.border, shape)
            .tap(onClick = onClick).padding(horizontal = 14.dp, vertical = Space.s3),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(Radius.md)).background(c.raised), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(20.dp), tint = if (active) c.accent else c.muted)
        }
        Column(Modifier.weight(1f)) {
            Text(name, style = Type.bodyStrong, color = c.text)
            Text(kind, style = Type.caption, color = c.muted)
        }
        Text(status, style = Type.caption.copy(fontWeight = FontWeight.SemiBold), color = if (active) c.success else c.muted)
    }
}

/** Why playback on the TV failed, with the report to copy. */
@Composable
fun PlaybackProblemContent(problem: PlaybackProblem, onCopied: () -> Unit, onClose: () -> Unit) {
    val c = Theme.colors
    val clipboard = LocalClipboardManager.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.s1), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.tv_problem_title, problem.tvName), style = Type.title, color = c.text, textAlign = TextAlign.Center)
        Text(problem.message, style = Type.small, color = c.warning, textAlign = TextAlign.Center)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s3)) {
        problem.details?.let { details ->
            SecondaryButton(stringResource(R.string.pair_copy_details), null, { clipboard.setText(AnnotatedString(details)); onCopied() }, Modifier.weight(1f))
        }
        PrimaryButton(stringResource(R.string.close), onClose, Modifier.weight(1f))
    }
}

@Composable
fun PairSheetContent(state: PairState, onKey: (String) -> Unit, onRetry: () -> Unit, onCopied: () -> Unit) {
    val c = Theme.colors
    val clipboard = LocalClipboardManager.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.s1), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.pair_title), style = Type.title, color = c.text, textAlign = TextAlign.Center)
        val body = when (state.phase) {
            PairPhase.REQUESTING -> stringResource(R.string.pair_waiting, state.tv.name)
            PairPhase.FAILED -> state.message ?: ""
            else -> stringResource(R.string.pair_body, state.tv.name)
        }
        Text(body, style = Type.small, color = if (state.phase == PairPhase.FAILED) c.warning else c.muted, textAlign = TextAlign.Center)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s3, Alignment.CenterHorizontally)) {
        repeat(4) { i ->
            val current = i == state.pin.length && state.phase == PairPhase.ENTERING
            val shape = RoundedCornerShape(Radius.md)
            Box(
                Modifier.size(56.dp, 64.dp).then(if (current) Modifier.glow(c.accent, shape) else Modifier)
                    .clip(shape).background(c.surface).border(1.dp, if (current) c.accent else c.border, shape),
                contentAlignment = Alignment.Center,
            ) { Text(state.pin.getOrNull(i)?.toString() ?: "", style = Type.mono.copy(fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.Medium), color = c.text) }
        }
    }
    if (state.phase == PairPhase.DONE) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Check, null, Modifier.size(18.dp), tint = c.success)
            Text(stringResource(R.string.pair_done, state.tv.name), style = Type.bodyStrong, color = c.success)
        }
    }
    if (state.phase == PairPhase.FAILED) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s3)) {
            state.details?.let { details ->
                SecondaryButton(stringResource(R.string.pair_copy_details), null, { clipboard.setText(AnnotatedString(details)); onCopied() }, Modifier.weight(1f))
            }
            PrimaryButton(stringResource(R.string.retry), onRetry, Modifier.weight(1f))
        }
        return
    }
    val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "del")
    Column(verticalArrangement = Arrangement.spacedBy(Space.s2)) {
        keys.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
                row.forEach { k ->
                    val isDel = k == "del"
                    Box(
                        Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(Radius.md))
                            .background(if (isDel || k.isEmpty()) Color.Transparent else c.surface)
                            .then(if (k.isEmpty()) Modifier else Modifier.tap(label = if (isDel) stringResource(R.string.key_delete) else k, onClick = { onKey(k) })),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isDel) Icon(Icons.Delete, null, Modifier.size(20.dp), tint = c.text)
                        else if (k.isNotEmpty()) Text(k, style = Type.titleLg.copy(fontWeight = FontWeight.SemiBold), color = c.text)
                    }
                }
            }
        }
    }
}
