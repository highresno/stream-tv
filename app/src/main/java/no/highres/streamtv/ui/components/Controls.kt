package no.highres.streamtv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import no.highres.streamtv.ui.theme.Motion
import no.highres.streamtv.ui.theme.Radius
import no.highres.streamtv.ui.theme.Space
import no.highres.streamtv.ui.theme.Theme
import no.highres.streamtv.ui.theme.Type

/** Click with the shared "tap" feedback: a quick press-in scale. */
@Composable
fun Modifier.tap(enabled: Boolean = true, label: String? = null, role: Role = Role.Button, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, tween(Motion.MICRO), label = "tap")
    return this
        .scale(scale)
        .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier)
        .clickable(source, indication = null, enabled = enabled, role = role, onClick = onClick)
}

/** Lets a row scroll edge to edge inside a padded parent by widening it [horizontal] on each side. */
fun Modifier.bleed(horizontal: Dp): Modifier = this.layout { measurable, constraints ->
    val extra = horizontal.roundToPx() * 2
    val max = if (constraints.hasBoundedWidth) constraints.maxWidth + extra else constraints.maxWidth
    val placeable = measurable.measure(constraints.copy(minWidth = max, maxWidth = max))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
}

/** Lit accent glow, only for the active or primary element. */
fun Modifier.glow(color: Color, shape: Shape): Modifier =
    this.shadow(18.dp, shape, ambientColor = color, spotColor = color)

@Composable
fun RoundIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
    background: Color = Color.Transparent,
    tint: Color = Theme.colors.text,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier.size(size).clip(CircleShape).background(background).tap(label = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(iconSize), tint = tint) }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, lit: Boolean = false) {
    val c = Theme.colors
    val shape = RoundedCornerShape(Radius.md)
    Row(
        modifier
            .fillMaxWidth()
            .height(52.dp)
            .then(if (lit && enabled) Modifier.glow(c.accent, shape) else Modifier)
            .clip(shape)
            .background(if (enabled) c.accent else c.surface)
            .then(if (!enabled) Modifier.border(1.dp, c.border, shape) else Modifier)
            .tap(enabled = enabled, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(Space.s2, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val fg = if (enabled) c.onAccent else c.muted
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = fg)
        Text(text, style = Type.button, color = fg)
    }
}

@Composable
fun SecondaryButton(text: String, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Theme.colors
    val shape = RoundedCornerShape(Radius.md)
    Row(
        modifier.height(48.dp).clip(shape).background(c.surface).border(1.dp, c.border, shape).tap(onClick = onClick).padding(horizontal = Space.s3),
        horizontalArrangement = Arrangement.spacedBy(Space.s2, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = c.text)
        Text(text, style = Type.bodyStrong, color = c.text, maxLines = 1)
    }
}

/** Thin progress line; accent fill on a track. */
@Composable
fun ProgressLine(fraction: Float, modifier: Modifier = Modifier, track: Color = Theme.colors.border, height: Dp = 3.dp) {
    Box(modifier.height(height).clip(CircleShape).background(track)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(height).background(Theme.colors.accent))
    }
}
