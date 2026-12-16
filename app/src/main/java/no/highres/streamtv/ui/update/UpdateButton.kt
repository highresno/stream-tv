package no.highres.streamtv.ui.update

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import no.highres.streamtv.R
import no.highres.streamtv.ui.components.tap
import no.highres.streamtv.ui.theme.Icons
import no.highres.streamtv.ui.theme.Motion
import no.highres.streamtv.ui.theme.Theme
import no.highres.streamtv.update.UpdateUi

/** The round update button in the top-right corner: a dot for a new change, a ring while updating. */
@Composable
fun UpdateButton(ui: UpdateUi, open: Boolean, onClick: () -> Unit) {
    val c = Theme.colors
    val progress = ui.progress
    val label = stringResource(
        when {
            progress != null -> R.string.update_button_updating
            ui.newChange -> R.string.update_button_available
            else -> R.string.update_button
        },
    )
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(c.raised)
                .border(1.dp, if (open) c.accent else c.control.copy(alpha = 0.6f), CircleShape)
                .tap(label = label, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Update, null, Modifier.size(19.dp), tint = c.text) }

        if (progress != null) {
            val sweep by animateFloatAsState(progress.fraction * 360f, tween(Motion.STANDARD), label = "ring")
            Canvas(Modifier.size(44.dp)) {
                drawArc(c.accent, -90f, sweep, false, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            }
        } else if (ui.newChange) {
            val pulse = remember { Animatable(0.3f) }
            LaunchedEffect(Unit) {
                pulse.animateTo(1.4f, tween(840))
                pulse.animateTo(1f, tween(560))
            }
            Box(
                Modifier.align(Alignment.TopEnd).offset((-3).dp, 3.dp).scale(pulse.value).size(10.dp)
                    .clip(CircleShape).background(c.bg).padding(2.dp).clip(CircleShape).background(c.accent),
            )
        }
    }
}
