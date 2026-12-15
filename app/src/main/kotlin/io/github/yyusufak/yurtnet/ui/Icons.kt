package io.github.yyusufak.yurtnet.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The prototype's line icons (24x24, round caps and joins, stroke only), drawn from its SVG path data so the app
 * needs no icon library. Tint them through Icon(tint = ...): the stroke colour here is only a placeholder.
 */
object YurtIcons {
    private fun icon(name: String, strokeWidth: Float = 1.9f, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            for (p in paths) {
                addPath(
                    pathData = addPathNodes(p),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = strokeWidth,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    /** SVG path of a circle (two arcs). */
    private fun circle(cx: Float, cy: Float, r: Float) =
        "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0"

    /** SVG path of a rounded rectangle. */
    private fun rect(x: Float, y: Float, w: Float, h: Float, r: Float) =
        "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r $r v${h - 2 * r}a$r $r 0 0 1 ${-r} $r h${-(w - 2 * r)}" +
            "a$r $r 0 0 1 ${-r} ${-r} v${-(h - 2 * r)}a$r $r 0 0 1 $r ${-r}z"

    val Home: ImageVector by lazy { icon("home", 1.9f, "M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z") }

    val Restaurant: ImageVector by lazy {
        icon("restaurant", 1.9f, "M7 3v8M5 3v5a2 2 0 0 0 4 0V3M7 11v10M17 3c-2 0-3 2-3 5v4h3v9")
    }

    val Tools: ImageVector by lazy {
        icon("tools", 1.9f, rect(4f, 4f, 7f, 7f, 2f), rect(13f, 4f, 7f, 7f, 2f), rect(4f, 13f, 7f, 7f, 2f), rect(13f, 13f, 7f, 7f, 2f))
    }

    val Settings: ImageVector by lazy {
        icon("settings", 1.9f, "M4 7h10M18 7h2M4 17h4M12 17h8", circle(16f, 7f, 2f), circle(10f, 17f, 2f))
    }

    val Back: ImageVector by lazy { icon("back", 2f, "M15 6l-6 6 6 6") }
    val ChevronRight: ImageVector by lazy { icon("chevron_right", 2f, "M9 6l6 6-6 6") }
    val ChevronDown: ImageVector by lazy { icon("chevron_down", 2f, "M6 9l6 6 6-6") }
    val Speed: ImageVector by lazy { icon("speed", 1.9f, "M12 14l4-4M4 18a9 9 0 1 1 16 0") }
    val Quality: ImageVector by lazy { icon("quality", 1.9f, "M3 12h4l3 7 4-14 3 7h4") }
    val History: ImageVector by lazy { icon("history", 1.9f, circle(12f, 12f, 9f), "M12 7v5l3 2") }
}
