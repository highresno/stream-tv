package no.highres.streamtv.ui.update

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import no.highres.streamtv.R
import no.highres.streamtv.core.update.shortHash
import no.highres.streamtv.ui.theme.Motion
import no.highres.streamtv.ui.theme.Radius
import no.highres.streamtv.ui.theme.Space
import no.highres.streamtv.ui.theme.Theme
import no.highres.streamtv.ui.theme.Type
import no.highres.streamtv.update.ToastKind
import no.highres.streamtv.update.UpdateToast
import no.highres.streamtv.update.UpdateUi
import no.highres.streamtv.update.Updater

/** Toasts, the "something is playing" dialog and the full-window "Restarting" overlay. */
@Composable
fun UpdateMessages(ui: UpdateUi, updater: Updater, onView: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            ui.toast != null, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 58.dp, start = Space.s3, end = Space.s3),
            enter = fadeIn(tween(Motion.PANEL)), exit = fadeOut(tween(Motion.STANDARD)),
        ) { ui.toast?.let { ToastCard(it, updater, onView) } }

        if (ui.confirmPlaying) PlayingDialog(updater)

        AnimatedVisibility(ui.restarting, enter = fadeIn(tween(Motion.PANEL)), exit = fadeOut(tween(Motion.STANDARD))) {
            Restarting(shortHash(ui.progress?.targetSha.orEmpty()))
        }
    }
}

@Composable
private fun ToastCard(t: UpdateToast, updater: Updater, onView: () -> Unit) {
    val c = Theme.colors
    val shape = RoundedCornerShape(Radius.lg)
    val title = when (t.kind) {
        ToastKind.NEW_CHANGE -> stringResource(R.string.update_new_on_experimental)
        ToastKind.AUTO_COUNTDOWN -> stringResource(R.string.update_in_3)
        ToastKind.UPDATED -> stringResource(R.string.update_updated_to, t.hash)
        ToastKind.WAITING -> stringResource(R.string.update_waiting)
        ToastKind.CANCELLED -> stringResource(R.string.update_cancelled)
        ToastKind.BACK_ONLINE -> stringResource(R.string.update_back_online)
    }
    Column(
        Modifier.widthIn(max = 372.dp).fillMaxWidth()
            .shadow(16.dp, shape, ambientColor = c.shadow, spotColor = c.shadow)
            .clip(shape).background(c.glass).border(1.dp, c.border, shape)
            .padding(horizontal = 14.dp, vertical = Space.s3),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(title, style = Type.bodyStrong, color = c.text)
        if (t.message.isNotEmpty()) Text(t.message, style = Type.small, color = c.muted)
        val actions: List<Pair<String, () -> Unit>> = when (t.kind) {
            ToastKind.NEW_CHANGE -> listOf(stringResource(R.string.update_view) to onView, stringResource(R.string.update_not_now) to updater::dismissToast)
            ToastKind.AUTO_COUNTDOWN -> listOf(stringResource(R.string.update_stop) to updater::dismissToast)
            ToastKind.WAITING -> listOf(stringResource(R.string.update_stop_and_update) to updater::stopAndUpdate, stringResource(R.string.update_not_now) to updater::dismissToast)
            else -> emptyList()
        }
        if (actions.isNotEmpty()) Row(Modifier.padding(top = Space.s2), horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
            actions.forEachIndexed { i, (label, action) -> Btn(label, if (i == 0) BtnKind.PRIMARY else BtnKind.GHOST, small = true, onClick = action) }
        }
    }
}

@Composable
private fun PlayingDialog(updater: Updater) {
    val c = Theme.colors
    val shape = RoundedCornerShape(Radius.xl)
    Box(Modifier.fillMaxSize().background(c.scrim).clickable(MutableInteractionSource(), null, onClick = updater::dismissConfirm), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(Space.s4).widthIn(max = 400.dp).fillMaxWidth()
                .clip(shape).background(c.overlay).border(1.dp, c.border, shape)
                .clickable(MutableInteractionSource(), null) {}.padding(Space.s5),
            verticalArrangement = Arrangement.spacedBy(Space.s1),
        ) {
            Text(stringResource(R.string.update_playing_title), style = Type.heading, color = c.text)
            Text(stringResource(R.string.update_playing_body), style = Type.body, color = c.muted)
            Row(Modifier.fillMaxWidth().padding(top = Space.s3), horizontalArrangement = Arrangement.spacedBy(Space.s2, Alignment.End)) {
                Btn(stringResource(R.string.update_cancel), BtnKind.GHOST, onClick = updater::dismissConfirm)
                Btn(stringResource(R.string.update_stop_and_update), BtnKind.PRIMARY, onClick = { updater.updateSelected(force = true) })
            }
        }
    }
}

@Composable
private fun Restarting(hash: String) {
    val c = Theme.colors
    val turn by rememberInfiniteTransition(label = "spin").animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "spin")
    Box(Modifier.fillMaxSize().background(c.bg.copy(alpha = 0.95f)).clickable(MutableInteractionSource(), null) {}, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.s3)) {
            Canvas(Modifier.size(32.dp).rotate(turn)) {
                drawCircle(c.overlay, style = Stroke(3.dp.toPx()))
                drawArc(c.accent, -90f, 90f, false, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
            }
            Text(stringResource(R.string.update_restarting), style = Type.heading, color = c.text)
            if (hash.isNotEmpty()) Text(stringResource(R.string.update_opening, hash), style = Type.small, color = c.muted)
        }
    }
}
