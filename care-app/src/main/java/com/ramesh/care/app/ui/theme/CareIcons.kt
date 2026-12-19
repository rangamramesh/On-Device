package com.ramesh.care.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * The design's line icons (24 × 24, 2 px stroke, round caps), so the app needs no icon library.
 * Tint them with `Icon(tint = …)`.
 */
object CareIcons {
    val Sliders = stroke("M4 6h9M19 6h1M4 12h3M11 12h9M4 18h11M19 18h1" + circle(16f, 6f, 2.5f) + circle(8.5f, 12f, 2.5f) + circle(17f, 18f, 2.5f))
    val ShieldCheck = stroke("M12 3l7 3v5c0 4.5-3 8-7 10-4-2-7-5.5-7-10V6z M9 12l2 2 4-4")
    val MapPin = stroke("M12 21s-7-6.5-7-12a7 7 0 0 1 14 0c0 5.5-7 12-7 12z" + circle(12f, 9f, 2.5f))
    val Mic = stroke(rect(9f, 3f, 6f, 11f, 3f) + "M5 11a7 7 0 0 0 14 0M12 18v3")
    val Chevron = stroke("M9 6l6 6-6 6")
    val Calendar = stroke(rect(4f, 5f, 16f, 16f, 2f) + "M4 10h16M9 3v4M15 3v4")
    val Users = stroke(circle(9f, 8f, 3.5f) + "M3 20c0-3.3 2.7-6 6-6s6 2.7 6 6M16 4.5a3.5 3.5 0 0 1 0 7M18 14c2 .8 3 2.8 3 6")
    val File = stroke("M6 3h8l4 4v14H6z M14 3v4h4M9 12h6M9 16h6")
    val Close = stroke("M6 6l12 12M18 6L6 18")
    val Lock = stroke(rect(5f, 11f, 14f, 10f, 2f) + "M8 11V8a4 4 0 0 1 8 0v3")
    val Trash = stroke("M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13")
    val Back = stroke("M19 12H5M11 6l-6 6 6 6")
    val Warning = stroke("M12 4l9 16H3z M12 10v4M12 17h.01")
    val Activity = stroke("M3 12h4l2-5 4 10 2-5h6")
    val Bluetooth = stroke("M7 7l10 10-5 4V3l5 4L7 17")
    val Pencil = stroke("M4 20h4L19 9l-4-4L4 16z")
    val Clipboard = stroke(rect(5f, 4f, 14f, 17f, 2f) + "M9 4V3h6v1M9 11l2 2 4-4M9 17h6")
    val Eye = stroke("M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12z" + circle(12f, 12f, 3f))
    val Message = stroke("M4 18l1.5-4A8 8 0 1 1 9 19.5z")
    val Arrow = stroke("M5 12h14M13 6l6 6-6 6")
    val Check = stroke("M5 12l5 5 9-10")
    val Download = stroke("M12 4v11M7 10l5 5 5-5M5 20h14")
    val Plus = stroke("M12 5v14M5 12h14")
    val Stop = fill(rect(6f, 6f, 12f, 12f, 2.5f))
    val Pause = fill(rect(6f, 5f, 4f, 14f, 1.5f) + rect(14f, 5f, 4f, 14f, 1.5f))

    private fun circle(cx: Float, cy: Float, r: Float) =
        " M${cx - r} ${cy} a$r $r 0 1 0 ${2 * r} 0 a$r $r 0 1 0 ${-2 * r} 0"

    private fun rect(x: Float, y: Float, w: Float, h: Float, r: Float) =
        " M${x + r} $y h${w - 2 * r} a$r $r 0 0 1 $r $r v${h - 2 * r} a$r $r 0 0 1 ${-r} $r" +
            " h${-(w - 2 * r)} a$r $r 0 0 1 ${-r} ${-r} v${-(h - 2 * r)} a$r $r 0 0 1 $r ${-r} z"

    private fun stroke(d: String) = build(d, filled = false)
    private fun fill(d: String) = build(d, filled = true)

    private fun build(d: String, filled: Boolean): ImageVector =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = PathParser().parsePathString(d).toNodes(),
                fill = if (filled) SolidColor(Color.Black) else null,
                stroke = if (filled) null else SolidColor(Color.Black),
                strokeLineWidth = if (filled) 0f else 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()
}
