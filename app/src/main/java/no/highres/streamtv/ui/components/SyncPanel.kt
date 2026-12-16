package no.highres.streamtv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import no.highres.streamtv.R
import no.highres.streamtv.core.subtitle.Cue
import no.highres.streamtv.core.subtitle.SubtitleSync
import no.highres.streamtv.ui.theme.Icons
import no.highres.streamtv.ui.theme.Radius
import no.highres.streamtv.ui.theme.Space
import no.highres.streamtv.ui.theme.Theme
import no.highres.streamtv.ui.theme.Type
import java.util.Locale
import kotlin.math.abs

/**
 * Subtitle timing controls, shared by the phone player (over the video, away from the subtitles)
 * and the TV remote (in a sheet). Playback keeps running while you adjust.
 *
 * Fastest way: pick the line you hear with the arrows and tap "I just heard this line".
 * Fine tuning: Earlier/Later (100 ms a tap, faster while held) and ±1 s.
 */
@Composable
fun SyncPanel(
    cues: List<Cue>,
    offsetMs: Long,
    /** Playback position right now, read when a button is pressed (state ticks are too coarse). */
    positionNowMs: () -> Long,
    onOffset: (Long) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    note: String? = null,
) {
    val c = Theme.colors
    // Local copy so held buttons add up correctly before the new offset comes back from the player.
    var local by remember { mutableLongStateOf(offsetMs) }
    LaunchedEffect(offsetMs) { local = offsetMs }
    val current by rememberUpdatedState(local)
    fun set(v: Long) { local = SubtitleSync.clamp(v); onOffset(local) }

    var line by remember(cues) { mutableIntStateOf(SubtitleSync.nearestLine(cues, offsetMs, positionNowMs())) }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.s3)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.sync_title), style = Type.heading, color = c.text)
                Text(offsetLabel(local), style = Type.mono, color = if (local == 0L) c.muted else c.accent)
            }
            SmallButton(stringResource(R.string.sync_reset), enabled = local != 0L) { set(0) }
            Box(Modifier.padding(start = Space.s2)) { SmallButton(stringResource(R.string.sync_done), accent = true, onClick = onDone) }
        }

        // The line you hear: step through lines, then tap the moment it is spoken.
        val shape = RoundedCornerShape(Radius.lg)
        Column(
            Modifier.fillMaxWidth().clip(shape).background(c.surface).border(1.dp, c.border, shape).padding(Space.s2),
            verticalArrangement = Arrangement.spacedBy(Space.s2),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(Icons.ChevronLeft, stringResource(R.string.sync_prev_line), { if (line > 0) line-- }, size = 40.dp)
                Text(
                    cues.getOrNull(line)?.text?.replace(Regex("</?[ibu]>"), "") ?: stringResource(R.string.sync_no_line),
                    style = Type.bodyStrong, color = c.text, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).heightIn(min = 40.dp),
                )
                RoundIconButton(Icons.ChevronRight, stringResource(R.string.sync_next_line), { if (line < cues.lastIndex) line++ }, size = 40.dp)
            }
            PrimaryButton(
                stringResource(R.string.sync_heard_now),
                onClick = { cues.getOrNull(line)?.let { set(SubtitleSync.offsetToStartAt(it, positionNowMs())); if (line < cues.lastIndex) line++ } },
                modifier = Modifier.fillMaxWidth(),
                enabled = line in cues.indices,
            )
            Text(stringResource(R.string.sync_line_hint), style = Type.caption, color = c.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }

        Row(horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
            StepButton(stringResource(R.string.sync_minus_1s), Modifier.weight(1f)) { set(current - 1000) }
            StepButton(stringResource(R.string.sync_earlier_button), Modifier.weight(1.3f), repeat = true) { n -> set(current - SubtitleSync.stepForRepeat(n)) }
            StepButton(stringResource(R.string.sync_later_button), Modifier.weight(1.3f), repeat = true) { n -> set(current + SubtitleSync.stepForRepeat(n)) }
            StepButton(stringResource(R.string.sync_plus_1s), Modifier.weight(1f)) { set(current + 1000) }
        }
        if (note != null) Text(note, style = Type.caption, color = c.muted)
    }
}

@Composable
private fun offsetLabel(ms: Long): String {
    if (ms == 0L) return stringResource(R.string.sync_in_sync)
    val s = String.format(Locale.US, "%.2f", abs(ms) / 1000.0)
    return stringResource(if (ms > 0) R.string.sync_later else R.string.sync_earlier, s)
}

/**
 * A step button. With [repeat] it fires on touch down and keeps firing while held, faster over time.
 * Pointer handling is direct (not via press interactions), so quick taps inside a scrolling sheet
 * are never lost; TalkBack and other accessibility clicks fire one step.
 */
@Composable
private fun StepButton(label: String, modifier: Modifier, repeat: Boolean = false, onStep: (Int) -> Unit) {
    val c = Theme.colors
    val shape = RoundedCornerShape(Radius.md)
    val step by rememberUpdatedState(onStep)
    var pressed by remember { mutableStateOf(false) }
    val input = if (!repeat) Modifier.clickable(role = Role.Button) { step(0) } else Modifier
        .semantics { role = Role.Button; onClick(label) { step(0); true } }
        .pointerInput(Unit) {
            coroutineScope {
                awaitEachGesture {
                    awaitFirstDown()
                    pressed = true
                    val loop = launch {
                        var n = 0
                        step(n++)
                        delay(HOLD_START_MS)
                        while (true) { step(n++); delay(HOLD_REPEAT_MS) }
                    }
                    waitForUpOrCancellation()
                    loop.cancel()
                    pressed = false
                }
            }
        }
    Box(
        modifier.height(48.dp).clip(shape).background(if (pressed) c.raised else c.surface).border(1.dp, c.border, shape).then(input),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = Type.bodyStrong, color = c.text, maxLines = 1) }
}

@Composable
private fun SmallButton(label: String, accent: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val c = Theme.colors
    val shape = RoundedCornerShape(Radius.md)
    Box(
        Modifier.height(36.dp).clip(shape).background(if (accent) c.accent else c.surface)
            .border(1.dp, if (accent) c.accent else c.border, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = Space.s3),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = Type.small.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = when {
            accent -> c.onAccent
            enabled -> c.text
            else -> c.muted
        })
    }
}

private const val HOLD_START_MS = 400L
private const val HOLD_REPEAT_MS = 120L
