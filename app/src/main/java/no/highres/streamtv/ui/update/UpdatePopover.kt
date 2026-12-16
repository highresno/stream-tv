package no.highres.streamtv.ui.update

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import no.highres.streamtv.R
import no.highres.streamtv.core.update.Change
import no.highres.streamtv.core.update.Channel
import no.highres.streamtv.core.update.Pending
import no.highres.streamtv.core.update.checkedAgo
import no.highres.streamtv.core.update.relativeTime
import no.highres.streamtv.core.update.shortHash
import no.highres.streamtv.ui.components.ProgressLine
import no.highres.streamtv.ui.components.tap
import no.highres.streamtv.ui.theme.Icons
import no.highres.streamtv.ui.theme.Motion
import no.highres.streamtv.ui.theme.Radius
import no.highres.streamtv.ui.theme.Space
import no.highres.streamtv.ui.theme.Theme
import no.highres.streamtv.ui.theme.Type
import no.highres.streamtv.update.NoticeKind
import no.highres.streamtv.update.UpdateUi
import no.highres.streamtv.update.Updater

/** The update popover, anchored under the round button in the top-right corner. */
@Composable
fun UpdatePopover(visible: Boolean, ui: UpdateUi, updater: Updater, onDismiss: () -> Unit) {
    if (visible) androidx.activity.compose.BackHandler(onBack = onDismiss)
    Box(Modifier.fillMaxSize()) {
        if (visible) Box(Modifier.fillMaxSize().clickable(MutableInteractionSource(), null, onClick = onDismiss))
        AnimatedVisibility(
            visible,
            modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 58.dp, start = Space.s3, end = Space.s3),
            enter = fadeIn(tween(Motion.PANEL)) + scaleIn(tween(Motion.PANEL), initialScale = 0.985f),
            exit = fadeOut(tween(Motion.MICRO)) + scaleOut(tween(Motion.MICRO), targetScale = 0.985f),
        ) { Card(ui, updater, onDismiss) }
    }
}

@Composable
private fun Card(ui: UpdateUi, updater: Updater, onDismiss: () -> Unit) {
    val c = Theme.colors
    val shape = RoundedCornerShape(Radius.xl)
    var now by remember { mutableLongStateOf(Updater.nowSec()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = Updater.nowSec() } }
    Column(
        Modifier.widthIn(max = 372.dp).fillMaxWidth()
            .shadow(24.dp, shape, ambientColor = c.shadow, spotColor = c.shadow)
            .clip(shape).background(c.overlay.copy(alpha = 0.96f)).border(1.dp, c.border, shape)
            .clickable(MutableInteractionSource(), null) {}
            .heightIn(max = 640.dp).verticalScroll(rememberScrollState())
            .padding(Space.s4),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(stringResource(R.string.update_title), style = Type.heading, color = c.text, modifier = Modifier.weight(1f))
            Text(
                if (ui.checking) stringResource(R.string.update_checking)
                else if (ui.checkedAt > 0) stringResource(R.string.update_checked, checkedAgo(now, ui.checkedAt)) else "",
                style = Type.caption, color = c.muted,
            )
        }
        Segmented(ui.selected, enabled = ui.progress == null, onSelect = updater::select)
        ui.notice?.let { NoticeBox(it.kind, it.hash, ui, updater) }
        Body(ui, updater, now, onDismiss)
        if (ui.selected == Channel.EXPERIMENTAL && ui.installed == Channel.EXPERIMENTAL) {
            Rule()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.update_auto), style = Type.body, color = c.text, modifier = Modifier.weight(1f))
                Switch(ui.autoUpdate, updater::setAutoUpdate)
            }
        }
        if (ui.history.isNotEmpty()) History(ui, now)
    }
}

@Composable
private fun Body(ui: UpdateUi, updater: Updater, now: Long, onDismiss: () -> Unit) {
    val c = Theme.colors
    val progress = ui.progress
    if (progress != null) {
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(Space.s1)) {
            Text(stringResource(R.string.update_updating_to, shortHash(progress.targetSha)), style = Type.bodyStrong, color = c.text)
            if (progress.targetMessage.isNotEmpty()) Text(progress.targetMessage, style = Type.small, color = c.muted)
        }
        Column {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(progress.stepName, style = Type.bodyStrong, color = c.text, modifier = Modifier.weight(1f))
                Text("${(progress.fraction * 100).toInt()}%", style = Type.body, color = c.muted)
            }
            ProgressLine(progress.fraction, Modifier.fillMaxWidth().padding(vertical = 10.dp), track = c.surface, height = 6.dp)
            Row {
                Text(progress.detail, style = Type.caption, color = c.muted, modifier = Modifier.weight(1f))
                Text(stringResource(R.string.update_step_of, progress.step, progress.steps), style = Type.caption, color = c.muted)
            }
        }
        Btn(stringResource(R.string.update_cancel), BtnKind.SECONDARY, Modifier.fillMaxWidth(), enabled = progress.cancellable, onClick = updater::cancel)
        return
    }
    val selectedName = stringResource(if (ui.selected == Channel.STABLE) R.string.update_stable else R.string.update_experimental)
    if (ui.selected in ui.empty) {
        Text(stringResource(R.string.update_nothing_yet, selectedName), style = Type.body, color = c.muted)
        return
    }
    when (val p = ui.pending) {
        null -> Spacer(Modifier.height(Space.s2))
        Pending.UpToDate -> {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s3)) {
                Box(Modifier.size(28.dp).border(1.5.dp, c.accent, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Check, null, Modifier.size(16.dp), tint = c.accent)
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.update_up_to_date), style = Type.bodyStrong, color = c.text)
                    Text(ui.installedMessage, style = Type.small, color = c.muted)
                    Text("${shortHash(ui.installedSha)} · ${relativeTime(now, ui.installedTime)}", style = Type.caption, color = c.muted)
                }
            }
            Btn(stringResource(R.string.update_check), BtnKind.SECONDARY, Modifier.fillMaxWidth(), enabled = !ui.checking, onClick = updater::checkNow)
        }
        is Pending.Update -> {
            Text(pluralStringResource(R.plurals.update_new_changes, p.total, p.total), style = Type.bodyStrong, color = c.text)
            Changes(p.changes, p.total, older = false, ui.flagged, now)
            Actions(stringResource(R.string.update_and_restart), updater, onDismiss)
        }
        is Pending.Switch -> {
            Changes(p.changes, p.changes.size, older = p.older, ui.flagged, now)
            Actions(stringResource(R.string.update_switch_and_restart), updater, onDismiss)
        }
    }
}

@Composable
private fun Actions(primary: String, updater: Updater, onDismiss: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.s1)) {
        Btn(primary, BtnKind.PRIMARY, Modifier.fillMaxWidth(), onClick = { updater.updateSelected() })
        Btn(stringResource(R.string.update_not_now), BtnKind.GHOST, Modifier.fillMaxWidth(), onClick = { updater.select(updater.ui.value.installed); onDismiss() })
    }
}

@Composable
private fun Changes(changes: List<Change>, total: Int, older: Boolean, flagged: Set<String>, now: Long) {
    val c = Theme.colors
    Column {
        changes.take(3).forEachIndexed { i, ch ->
            if (i > 0) Rule()
            Column(Modifier.padding(vertical = Space.s2), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (ch.message.isNotEmpty()) Text(ch.message, style = Type.body, color = c.text)
                val meta = buildList {
                    add(ch.short); add(relativeTime(now, ch.time))
                    if (older && i == 0) add(stringResource(R.string.update_older_than_current))
                    if (ch.sha in flagged) add(stringResource(R.string.update_crashed_last_time))
                }.joinToString(" · ")
                Text(meta, style = Type.caption, color = c.muted)
            }
        }
        if (total > 3) Text(stringResource(R.string.update_and_older, total - 3), style = Type.caption, color = c.muted)
    }
}

@Composable
private fun NoticeBox(kind: NoticeKind, hash: String, ui: UpdateUi, updater: Updater) {
    val c = Theme.colors
    val installed = shortHash(ui.installedSha)
    val (title, body, warn) = when (kind) {
        NoticeKind.OFFLINE -> Triple(stringResource(R.string.update_offline), null, true)
        NoticeKind.DOWNLOAD_FAILED -> Triple(stringResource(R.string.update_download_failed), stringResource(R.string.update_still_on, installed), false)
        NoticeKind.INSTALL_FAILED -> Triple(stringResource(R.string.update_install_failed), stringResource(R.string.update_still_on, installed), false)
        NoticeKind.CRASHED -> Triple(stringResource(R.string.update_crashed), stringResource(R.string.update_flagged, hash), false)
    }
    val shape = RoundedCornerShape(Radius.md)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(shape).background(c.surface)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(if (warn) c.warning else c.danger))
        Column(Modifier.padding(horizontal = Space.s3, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Type.bodyStrong, color = c.text)
            body?.let { Text(it, style = Type.small, color = c.muted) }
            Row(Modifier.padding(top = Space.s2), horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
                if (kind != NoticeKind.CRASHED) Btn(stringResource(R.string.update_try_again), BtnKind.SECONDARY, small = true, onClick = {
                    if (kind == NoticeKind.OFFLINE) updater.checkNow() else updater.updateSelected()
                })
                Btn(stringResource(R.string.update_dismiss), BtnKind.GHOST, small = true, onClick = updater::dismissNotice)
            }
        }
    }
}

@Composable
private fun History(ui: UpdateUi, now: Long) {
    val c = Theme.colors
    var open by remember { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, tween(Motion.STANDARD), label = "chevron")
    Rule()
    Row(Modifier.fillMaxWidth().height(32.dp).tap(onClick = { open = !open }), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.update_history), style = Type.body, color = c.muted, modifier = Modifier.weight(1f))
        Icon(Icons.ChevronDown, null, Modifier.size(18.dp).rotate(turn), tint = c.muted)
    }
    if (open) Column {
        ui.history.forEachIndexed { i, h ->
            if (i > 0) Rule()
            Column(Modifier.padding(vertical = Space.s2), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                h.notes.ifEmpty { listOf("") }.forEach { if (it.isNotEmpty()) Text(it, style = Type.body, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                val channel = stringResource(if (h.channel == "stable") R.string.update_stable else R.string.update_experimental)
                Text("${relativeTime(now, h.time)} · $channel · ${shortHash(h.sha)}", style = Type.caption, color = c.muted)
            }
        }
    }
}

@Composable
private fun Segmented(selected: Channel, enabled: Boolean, onSelect: (Channel) -> Unit) {
    val c = Theme.colors
    val outer = RoundedCornerShape(Radius.md)
    Row(
        Modifier.fillMaxWidth().clip(outer).background(c.surface).border(1.dp, c.border, outer).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        listOf(Channel.STABLE to R.string.update_stable, Channel.EXPERIMENTAL to R.string.update_experimental).forEach { (ch, label) ->
            val on = ch == selected
            val inner = RoundedCornerShape(7.dp)
            Box(
                Modifier.weight(1f).height(38.dp).clip(inner)
                    .background(if (on) c.raised else Color.Transparent)
                    .then(if (on) Modifier.border(1.dp, c.accent, inner) else Modifier)
                    .semantics { this.selected = on }
                    .tap(enabled = enabled, role = Role.RadioButton, onClick = { onSelect(ch) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(label), style = Type.bodyStrong, color = if (on) c.text else c.muted.copy(alpha = if (enabled) 1f else 0.5f))
            }
        }
    }
}

@Composable
private fun Switch(on: Boolean, onChange: (Boolean) -> Unit) {
    val c = Theme.colors
    val x by animateFloatAsState(if (on) 18f else 0f, tween(Motion.STANDARD), label = "switch")
    Box(Modifier.size(56.dp, 44.dp).tap(role = Role.Switch, onClick = { onChange(!on) }), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(40.dp, 22.dp).clip(CircleShape)
                .background(if (on) c.accent.copy(alpha = 0.28f) else c.surface)
                .border(1.dp, if (on) c.accent else c.control, CircleShape),
        ) {
            Box(Modifier.padding(3.dp).offset(x = x.dp).size(14.dp).clip(CircleShape).background(if (on) c.accent else c.muted))
        }
    }
}

@Composable
private fun Rule() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Theme.colors.border))
}

enum class BtnKind { PRIMARY, SECONDARY, GHOST }

/** Popover button: 44dp touch height (36dp look on small). */
@Composable
fun Btn(text: String, kind: BtnKind, modifier: Modifier = Modifier, enabled: Boolean = true, small: Boolean = false, onClick: () -> Unit) {
    val c = Theme.colors
    val shape = RoundedCornerShape(Radius.md)
    val (bg, fg) = when (kind) {
        BtnKind.PRIMARY -> c.accent to c.onAccent
        BtnKind.SECONDARY -> c.raised to c.text
        BtnKind.GHOST -> Color.Transparent to c.muted
    }
    Box(
        modifier.height(if (small) 36.dp else 44.dp).clip(shape).background(bg)
            .then(if (kind == BtnKind.SECONDARY) Modifier.border(1.dp, c.control.copy(alpha = 0.6f), shape) else Modifier)
            .tap(enabled = enabled, onClick = onClick).padding(horizontal = Space.s4),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = if (small) Type.small else Type.bodyStrong, color = fg.copy(alpha = if (enabled) 1f else 0.45f), maxLines = 1) }
}
