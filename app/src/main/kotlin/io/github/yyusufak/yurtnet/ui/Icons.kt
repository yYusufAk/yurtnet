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

    /** A wide widget above two app icons. */
    val Widget: ImageVector by lazy { icon("widget", 1.9f, rect(4f, 4f, 16f, 7f, 2f), rect(4f, 14f, 6f, 6f, 2f), rect(14f, 14f, 6f, 6f, 2f)) }
    val Star: ImageVector by lazy { icon("star", 1.9f, "M12 3.5l2.6 5.4 5.9.8-4.3 4.1 1 5.9L12 16.9l-5.2 2.8 1-5.9L3.5 9.7l5.9-.8z") }

    val Check: ImageVector by lazy { icon("check", 2.4f, "M5 12.5l4.5 4.5L19 7.5") }
    val Back: ImageVector by lazy { icon("back", 2f, "M15 6l-6 6 6 6") }
    val ChevronRight: ImageVector by lazy { icon("chevron_right", 2f, "M9 6l6 6-6 6") }
    val ChevronDown: ImageVector by lazy { icon("chevron_down", 2f, "M6 9l6 6 6-6") }
    val Speed: ImageVector by lazy { icon("speed", 1.9f, "M12 14l4-4M4 18a9 9 0 1 1 16 0") }
    val Quality: ImageVector by lazy { icon("quality", 1.9f, "M3 12h4l3 7 4-14 3 7h4") }
    val Copy: ImageVector by lazy { icon("copy", 1.9f, rect(9f, 9f, 11f, 11f, 2f), "M5 15V5a1 1 0 0 1 1-1h9") }
    val Wifi: ImageVector by lazy { icon("wifi", 2f, "M2 9a15 15 0 0 1 20 0M5 12.5a10 10 0 0 1 14 0M8.5 16a5 5 0 0 1 7 0", circle(12f, 19.5f, 1f)) }
    val WifiOff: ImageVector by lazy { icon("wifi_off", 2f, "M2 9a15 15 0 0 1 20 0M5 12.5a10 10 0 0 1 14 0M8.5 16a5 5 0 0 1 7 0M3 3l18 18") }
    val Shield: ImageVector by lazy { icon("shield", 1.9f, "M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z") }
    val Key: ImageVector by lazy { icon("key", 1.9f, circle(8f, 15f, 4f), "M11 12l9-9M17 6l3 3") }
    val Lock: ImageVector by lazy { icon("lock", 1.9f, rect(5f, 11f, 14f, 10f, 2f), "M8 11V7a4 4 0 0 1 8 0v4") }
    val Refresh: ImageVector by lazy { icon("refresh", 2f, "M20 12a8 8 0 1 1-2.3-5.7M20 4v5h-5") }
    val Plus: ImageVector by lazy { icon("plus", 2f, "M12 5v14M5 12h14") }
    val Pencil: ImageVector by lazy { icon("pencil", 1.9f, "M4 20h4L19 9l-4-4L4 16z") }
    val Trash: ImageVector by lazy { icon("trash", 1.9f, "M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13") }
    val Calendar: ImageVector by lazy { icon("calendar", 2f, rect(4f, 5f, 16f, 15f, 2f), "M4 10h16M9 3v4M15 3v4") }
    val Suitcase: ImageVector by lazy { icon("suitcase", 1.9f, rect(3f, 8f, 18f, 12f, 2f), "M9 8V5a1 1 0 0 1 1-1h4a1 1 0 0 1 1 1v3M3 13h18") }
    val History: ImageVector by lazy { icon("history", 1.9f, circle(12f, 12f, 9f), "M12 7v5l3 2") }
}
