package no.highres.streamtv.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import no.highres.streamtv.R

/** Refined Futurism tokens, same values as the approved prototype. Never hard-code these in widgets. */
@Immutable
data class Colors(
    val bg: Color,
    val surface: Color,
    val raised: Color,
    val overlay: Color,
    val border: Color,
    val control: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val glass: Color,
    val scrim: Color,
    val shadow: Color,
    /** Text on top of posters and artwork, the same in both themes. */
    val onArt: Color = Color(0xFFF4F2FA),
    /** Behind video and its letterbox bars, the same in both themes. */
    val video: Color = Color.Black,
    val isDark: Boolean,
)

val DarkColors = Colors(
    bg = Color(0xFF111113), surface = Color(0xFF1C1C20), raised = Color(0xFF26262C), overlay = Color(0xFF2E2E35),
    border = Color(0xFF34343B), control = Color(0xFF78787E), text = Color(0xFFEEEEF2), muted = Color(0xFF9696A2),
    accent = Color(0xFFB9A5F6), onAccent = Color(0xFF14121C), success = Color(0xFF3DD6A6), warning = Color(0xFFF2B84B), danger = Color(0xFFFF8F66),
    glass = Color(0xDB1C1C20), scrim = Color(0x8C000000), shadow = Color(0x8C000000), isDark = true,
)

val LightColors = Colors(
    bg = Color(0xFFF0F0F3), surface = Color(0xFFFAFAFC), raised = Color(0xFFFFFFFF), overlay = Color(0xFFFFFFFF),
    border = Color(0xFFDADAE1), control = Color(0xFF8A8A90), text = Color(0xFF202027), muted = Color(0xFF6C6C78),
    accent = Color(0xFF7654B3), onAccent = Color(0xFFFFFFFF), success = Color(0xFF00775A), warning = Color(0xFF8A5A00), danger = Color(0xFFB93C00),
    glass = Color(0xDBFAFAFC), scrim = Color(0x59202027), shadow = Color(0x24202027), isDark = false,
)

object Space {
    val s1 = 4.dp; val s2 = 8.dp; val s3 = 12.dp; val s4 = 16.dp; val s5 = 20.dp; val s6 = 24.dp; val s7 = 28.dp; val s8 = 32.dp
}

object Radius {
    val sm = 6.dp; val md = 10.dp; val lg = 14.dp; val xl = 20.dp
}

object Motion {
    const val MICRO = 120
    const val STANDARD = 200
    const val PANEL = 260
}

/** 44dp minimum touch target. */
val TouchTarget = 44.dp

@OptIn(ExperimentalTextApi::class)
private fun nunito(w: Int) = Font(R.font.nunito, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
@OptIn(ExperimentalTextApi::class)
private fun mono(w: Int) = Font(R.font.jetbrains_mono, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

val Nunito = FontFamily(nunito(400), nunito(500), nunito(600), nunito(700))
val Mono = FontFamily(mono(400), mono(500))

object Type {
    val titleLg = TextStyle(fontFamily = Nunito, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.2).sp)
    val title = TextStyle(fontFamily = Nunito, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 24.sp)
    val heading = TextStyle(fontFamily = Nunito, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp)
    val body = TextStyle(fontFamily = Nunito, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp)
    val bodyStrong = body.copy(fontWeight = FontWeight.SemiBold)
    val small = TextStyle(fontFamily = Nunito, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp)
    val caption = TextStyle(fontFamily = Nunito, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp)
    val mono = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp)
    val button = TextStyle(fontFamily = Nunito, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 22.sp)
}

val LocalColors = staticCompositionLocalOf { DarkColors }

object Theme {
    val colors: Colors @Composable get() = LocalColors.current
}

/** Theme follows the phone's light or dark setting. */
@Composable
fun StreamTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) DarkColors else LightColors
    CompositionLocalProvider(LocalColors provides colors, content = content)
}
