package app.zakhm

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** What each icon shows. They share one stroke, drawn on a 24-unit grid like Material's icons. */
internal enum class DashIcon {
    GUIDE, CAR, SOURCE, DISPLAY, G_FORCE, TOOLS, BACK, FORWARD,
    MAP, WHEEL, SETTINGS, UPDATE, DELETE, EXPORT, PLAY, PAUSE, FIT, FOLLOW, LIST, CLOSE,
}

/** Arrows that point the way the page moves, so they turn round in Arabic. */
private val DIRECTIONAL = setOf(DashIcon.BACK, DashIcon.FORWARD, DashIcon.LIST)

/** An icon, drawn here because the app carries no icon library. */
@Composable
internal fun DashIconImage(icon: DashIcon, color: Color, modifier: Modifier = Modifier) {
    val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl && icon in DIRECTIONAL
    Canvas(modifier.size(24.dp)) {
        if (mirrored) scale(-1f, 1f) { draw(icon, color) } else draw(icon, color)
    }
}

private fun DrawScope.draw(icon: DashIcon, color: Color) {
    val unit = size.width / 24f
    val pen = Stroke(width = 2f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun p(x: Float, y: Float) = Offset(x * unit, y * unit)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(color, p(x1, y1), p(x2, y2), pen.width, StrokeCap.Round)
    fun path(build: Path.() -> Unit) = drawPath(Path().apply(build), color, style = pen)
    fun solid(build: Path.() -> Unit) = Path().apply(build).let {
        drawPath(it, color)
        drawPath(it, color, style = Stroke(1.6f * unit, join = StrokeJoin.Round))
    }
    fun Path.to(x: Float, y: Float) = lineTo(x * unit, y * unit)
    fun Path.from(x: Float, y: Float) = moveTo(x * unit, y * unit)
    fun Path.curve(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) = cubicTo(x1 * unit, y1 * unit, x2 * unit, y2 * unit, x * unit, y * unit)

    when (icon) {
        DashIcon.GUIDE -> {
            drawCircle(color, 9f * unit, p(12f, 12f), style = pen)
            line(12f, 11f, 12f, 16.5f)
            drawCircle(color, 1.3f * unit, p(12f, 7.6f))
        }
        DashIcon.CAR -> {
            path {
                from(3f, 16f); to(3f, 12.5f); to(5.5f, 11.5f); to(8f, 7.5f); to(15.5f, 7.5f)
                to(18.5f, 11.5f); to(21f, 12.5f); to(21f, 16f); to(19.5f, 16f)
                from(8.5f, 16f); to(15.5f, 16f)
                from(4.5f, 16f); to(3f, 16f)
                from(5.5f, 11.5f); to(18.5f, 11.5f)
            }
            drawCircle(color, 2f * unit, p(6.5f, 16.5f), style = pen)
            drawCircle(color, 2f * unit, p(17.5f, 16.5f), style = pen)
        }
        DashIcon.SOURCE -> {
            // A gauge: where the speed reading comes from.
            drawArc(color, 150f, 240f, false, p(3f, 4f), Size(18f * unit, 18f * unit), style = pen)
            line(12f, 13f, 16.5f, 8.5f)
            drawCircle(color, 1.6f * unit, p(12f, 13f))
        }
        DashIcon.DISPLAY -> {
            drawRoundRect(color, p(7f, 2.5f), Size(10f * unit, 19f * unit), CornerRadius(2.5f * unit), style = pen)
            line(10.5f, 18.5f, 13.5f, 18.5f)
        }
        DashIcon.G_FORCE -> {
            drawCircle(color, 9f * unit, p(12f, 12f), style = pen)
            drawCircle(color, 4.5f * unit, p(12f, 12f), style = Stroke(width = 1.4f * unit))
            drawCircle(color, 2.2f * unit, p(15.5f, 9f))
        }
        DashIcon.TOOLS -> {
            // Start again: calibrate, reset peaks.
            drawArc(color, -60f, 290f, false, p(4f, 4f), Size(16f * unit, 16f * unit), style = pen)
            path { from(16f, 3f); to(16.5f, 6.7f); to(12.8f, 7.3f) }
        }
        DashIcon.BACK -> path { from(19f, 12f); to(5f, 12f); from(11f, 6f); to(5f, 12f); to(11f, 18f) }
        DashIcon.FORWARD -> path { from(9.5f, 6f); to(15.5f, 12f); to(9.5f, 18f) }
        DashIcon.MAP -> {
            // A road from where it began to where it leads.
            path {
                from(6f, 19f)
                curve(6f, 13f, 12f, 15f, 12f, 11.5f)
                curve(12f, 8f, 18f, 10f, 18f, 5.5f)
            }
            drawCircle(color, 2.2f * unit, p(6f, 19f))
            drawCircle(color, 2.4f * unit, p(18f, 5f), style = pen)
        }
        DashIcon.WHEEL -> {
            // A steering wheel: a rim, a hub and three spokes.
            drawCircle(color, 9f * unit, p(12f, 12f), style = pen)
            drawCircle(color, 2.4f * unit, p(12f, 12f))
            line(4f, 11f, 9.8f, 12f)
            line(20f, 11f, 14.2f, 12f)
            line(12f, 14.4f, 12f, 20f)
        }
        DashIcon.SETTINGS -> listOf(6f to 16f, 12f to 8f, 18f to 14f).forEach { (y, knob) ->
            line(3.5f, y, knob - 2.6f, y)
            line(knob + 2.6f, y, 20.5f, y)
            drawCircle(color, 2.4f * unit, p(knob, y), style = pen)
        }
        DashIcon.UPDATE -> {
            path { from(12f, 4f); to(12f, 14.5f); from(7.5f, 10.5f); to(12f, 15f); to(16.5f, 10.5f) }
            line(5f, 20f, 19f, 20f)
        }
        DashIcon.DELETE -> path {
            from(4.5f, 6.5f); to(19.5f, 6.5f)
            from(9.5f, 6.5f); to(9.5f, 4f); to(14.5f, 4f); to(14.5f, 6.5f)
            from(6.5f, 6.5f); to(7.3f, 20f); to(16.7f, 20f); to(17.5f, 6.5f)
            from(10.3f, 10.5f); to(10.5f, 16.3f)
            from(13.7f, 10.5f); to(13.5f, 16.3f)
        }
        DashIcon.EXPORT -> path {
            // Out of the box, to another app.
            from(12f, 14.5f); to(12f, 3.5f); from(7.5f, 8f); to(12f, 3.5f); to(16.5f, 8f)
            from(8f, 11.5f); to(5f, 11.5f); to(5f, 20.5f); to(19f, 20.5f); to(19f, 11.5f); to(16f, 11.5f)
        }
        DashIcon.PLAY -> solid { from(8f, 5.5f); to(18.5f, 12f); to(8f, 18.5f); close() }
        DashIcon.PAUSE -> {
            drawRoundRect(color, p(7f, 5f), Size(3.6f * unit, 14f * unit), CornerRadius(1.2f * unit))
            drawRoundRect(color, p(13.4f, 5f), Size(3.6f * unit, 14f * unit), CornerRadius(1.2f * unit))
        }
        DashIcon.FIT -> path {
            from(4f, 9f); to(4f, 4f); to(9f, 4f)
            from(15f, 4f); to(20f, 4f); to(20f, 9f)
            from(20f, 15f); to(20f, 20f); to(15f, 20f)
            from(9f, 20f); to(4f, 20f); to(4f, 15f)
        }
        DashIcon.FOLLOW -> {
            drawCircle(color, 6.2f * unit, p(12f, 12f), style = pen)
            drawCircle(color, 2.4f * unit, p(12f, 12f))
            line(12f, 2.5f, 12f, 5.5f)
            line(12f, 18.5f, 12f, 21.5f)
            line(2.5f, 12f, 5.5f, 12f)
            line(18.5f, 12f, 21.5f, 12f)
        }
        DashIcon.LIST -> listOf(6.5f, 12f, 17.5f).forEach { y ->
            drawCircle(color, 1.4f * unit, p(5f, y))
            line(9.5f, y, 20f, y)
        }
        DashIcon.CLOSE -> path { from(6f, 6f); to(18f, 18f); from(18f, 6f); to(6f, 18f) }
    }
}
