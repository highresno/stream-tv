package no.highres.streamtv.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Lucide outline icons (1.5 stroke), drawn from their SVG paths. Tint with Icon(tint=...). */
object Icons {
    private fun rect(x: Float, y: Float, w: Float, h: Float, r: Float): String {
        val iw = w - 2 * r; val ih = h - 2 * r
        return "M${x + r},${y}h${iw}a$r,$r 0 0 1 $r,${r}v${ih}a$r,$r 0 0 1 -$r,${r}h-${iw}a$r,$r 0 0 1 -$r,-${r}v-${ih}a$r,$r 0 0 1 $r,-${r}z"
    }

    private fun icon(name: String, strokes: List<String>, fills: List<String> = emptyList()) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            strokes.forEach {
                addPath(
                    pathData = addPathNodes(it), stroke = SolidColor(Color.Black), strokeLineWidth = 1.5f,
                    strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
                )
            }
            fills.forEach { addPath(pathData = addPathNodes(it), fill = SolidColor(Color.Black)) }
        }.build()

    val Tv = icon("tv", listOf(rect(2f, 7f, 20f, 15f, 2f), "M17 2l-5 5-5-5"))
    val Phone = icon("smartphone", listOf(rect(5f, 2f, 14f, 20f, 2f), "M12 18h.01"))
    val ChevronLeft = icon("chevron-left", listOf("M15 18l-6-6 6-6"))
    val ChevronRight = icon("chevron-right", listOf("M9 18l6-6-6-6"))
    val ChevronDown = icon("chevron-down", listOf("M6 9l6 6 6-6"))
    val Play = icon("play", emptyList(), listOf("M6 3L20 12 6 21z"))
    val Pause = icon("pause", emptyList(), listOf(rect(14f, 4f, 4f, 16f, 1f), rect(6f, 4f, 4f, 16f, 1f)))
    val Back10 = icon("rotate-ccw", listOf("M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8", "M3 3v5h5"))
    val Forward10 = icon("rotate-cw", listOf("M21 12a9 9 0 1 1-9-9c2.52 0 4.93 1 6.74 2.74L21 8", "M21 3v5h-5"))
    val Captions = icon("captions", listOf(rect(3f, 5f, 18f, 14f, 2f), "M7 15h4M15 15h2M7 11h2M13 11h4"))
    val Stop = icon("square", listOf(rect(5f, 5f, 14f, 14f, 2f)))
    val FilePlus = icon(
        "file-plus",
        listOf("M15 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7z", "M14 2v4a2 2 0 0 0 2 2h4", "M9 15h6M12 18v-6"),
    )
    val Delete = icon(
        "delete",
        listOf("M10 5a2 2 0 0 0-1.344.519l-6.328 5.74a1 1 0 0 0 0 1.481l6.328 5.741A2 2 0 0 0 10 19h10a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2z", "M12 9l6 6M18 9l-6 6"),
    )
    val Check = icon("check", listOf("M20 6L9 17l-5-5"))
    val Link = icon("link", listOf("M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71", "M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71"))
    val Search = icon("search", listOf("M11 4a7 7 0 1 0 0 14a7 7 0 1 0 0-14z", "M21 21l-4.3-4.3"))
    val Timing = icon("timer", listOf("M12 5a8 8 0 1 0 0 16a8 8 0 1 0 0-16z", "M12 9v4l2 2", "M10 2h4"))
    val Refresh = icon(
        "refresh-cw",
        listOf("M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8", "M21 3v5h-5", "M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16", "M8 16H3v5"),
    )
    val Folder = icon("folder", listOf("M20 20a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.9a2 2 0 0 1-1.69-.9L9.6 3.9A2 2 0 0 0 7.93 3H4a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2z"))
    /** The standard update button icon (same as in Magnus's other apps). */
    val Update = icon("update", listOf("M20 11a8.1 8.1 0 0 0-15.5-2m-.5-4v4h4", "M4 13a8.1 8.1 0 0 0 15.5 2m.5 4v-4h-4"))
    val FolderSync = icon(
        "folder-sync",
        listOf(
            "M9 20H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h3.9a2 2 0 0 1 1.69.9l.81 1.2a2 2 0 0 0 1.67.9H20a2 2 0 0 1 2 2v.5",
            "M12 10v4h4", "M12 14l1.535-1.605a5 5 0 0 1 8 1.5", "M22 22v-4h-4", "M22 18l-1.535 1.605a5 5 0 0 1-8-1.5",
        ),
    )
}
