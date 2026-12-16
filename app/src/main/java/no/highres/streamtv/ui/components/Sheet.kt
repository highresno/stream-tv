package no.highres.streamtv.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import no.highres.streamtv.ui.theme.Motion
import no.highres.streamtv.ui.theme.Radius
import no.highres.streamtv.ui.theme.Space
import no.highres.streamtv.ui.theme.Theme
import no.highres.streamtv.ui.theme.Type

/** Bottom sheet on a scrim. The one sheet used for film details, TV picker and pairing. */
@Composable
fun Sheet(visible: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val c = Theme.colors
    if (visible) BackHandler(onBack = onDismiss)
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(visible, enter = fadeIn(tween(Motion.STANDARD)), exit = fadeOut(tween(Motion.STANDARD))) {
            Box(
                Modifier.fillMaxSize().background(c.scrim)
                    .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
            )
        }
        AnimatedVisibility(
            visible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(Motion.PANEL)) { it / 3 } + fadeIn(tween(Motion.PANEL)),
            exit = slideOutVertically(tween(Motion.STANDARD)) { it / 3 } + fadeOut(tween(Motion.STANDARD)),
        ) {
            val shape = RoundedCornerShape(topStart = Radius.xl, topEnd = Radius.xl)
            Column(
                Modifier.fillMaxWidth()
                    .shadow(24.dp, shape, ambientColor = c.shadow, spotColor = c.shadow)
                    .clip(shape)
                    .background(c.overlay)
                    .clickable(remember { MutableInteractionSource() }, indication = null) {}
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(start = Space.s5, end = Space.s5, top = Space.s3, bottom = Space.s7),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Box(Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp).clip(CircleShape).background(c.border))
                content()
            }
        }
    }
}

/** Short status message at the top, on glass. */
@Composable
fun Toast(text: String?, modifier: Modifier = Modifier) {
    val c = Theme.colors
    AnimatedVisibility(text != null, modifier = modifier, enter = fadeIn(tween(Motion.STANDARD)), exit = fadeOut(tween(Motion.STANDARD))) {
        val shape = RoundedCornerShape(Radius.lg)
        Text(
            text ?: "",
            style = Type.small,
            color = c.text,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = Space.s5).fillMaxWidth()
                .shadow(16.dp, shape, ambientColor = c.shadow, spotColor = c.shadow)
                .clip(shape).background(c.glass).padding(horizontal = Space.s4, vertical = Space.s3),
        )
    }
}
