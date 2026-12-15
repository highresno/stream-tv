package no.highres.streamtv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import no.highres.streamtv.ui.theme.Theme

/** Fallback artwork colours (the prototype's gradients), picked from the title so a film keeps its colour. */
private val artPalette = listOf(
    Color(0xFF4A5BB0) to Color(0xFF0D0F24),
    Color(0xFFC46A3A) to Color(0xFF25100A),
    Color(0xFF8C8F98) to Color(0xFF141518),
    Color(0xFF3A9DB0) to Color(0xFF071A1F),
    Color(0xFFC9A23E) to Color(0xFF211806),
    Color(0xFF9A4EA6) to Color(0xFF170A1A),
    Color(0xFF2F6B5E) to Color(0xFF0C1F1B),
)

fun artColors(seed: String): Pair<Color, Color> = artPalette[(seed.hashCode() and 0x7fffffff) % artPalette.size]

fun artBrush(seed: String): Brush {
    val (a, b) = artColors(seed)
    return Brush.linearGradient(listOf(a, b))
}

/**
 * Poster or backdrop. With [imageUrl] it shows the TMDB image; otherwise a gradient with the title on it.
 * The caller clips and sizes it.
 */
@Composable
fun Artwork(
    imageUrl: String?,
    title: String,
    modifier: Modifier = Modifier,
    titleStyle: TextStyle? = null,
    titlePadding: Dp = 8.dp,
) {
    Box(modifier.background(artBrush(title))) {
        if (imageUrl != null) {
            AsyncImage(model = imageUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else if (titleStyle != null) {
            Text(
                title,
                style = titleStyle,
                color = Theme.colors.onArt,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(titlePadding),
            )
        }
    }
}
