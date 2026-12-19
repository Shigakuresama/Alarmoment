package app.bridgealarm

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*

/** A shared 32-unit grid keeps the five destinations crisp at navigation size. */
@Composable
internal fun DestinationGlyph(item: Destination, selected: Boolean, modifier: Modifier) {
    val active =
        animateFloatAsState(
            if (selected) 1f else 0f,
            spring(dampingRatio = .7f, stiffness = 430f),
            label = "Selected destination",
        )
    val passive = colors.onSurfaceVariant
    val strong = colors.primary
    val warm = if (colors.background.luminance() > .5f) Color(0xFFB64D25) else Peach
    Canvas(modifier) {
        val progress = active.value
        val blend = progress.coerceIn(0f, 1f)
        val line = lerp(passive, strong, blend)
        val accent = lerp(passive, warm, blend)
        val unit = size.minDimension / 32f
        scale(unit, unit, pivot = Offset.Zero) {
            scale(.93f + .07f * progress, pivot = Offset(16f, 16f)) {
                when (item) {
                    Destination.ALARMS -> clockGlyph(line, accent, progress)
                    Destination.BUBBLES -> bubbleGlyph(line, accent, progress)
                    Destination.CALENDARS -> calendarGlyph(line, accent, progress)
                    Destination.GROUPS -> peopleGlyph(line, accent, progress)
                    Destination.SETTINGS -> settingsGlyph(line, accent, progress)
                    else -> error("Only main destinations have a navigation icon")
                }
            }
        }
    }
}

private val Outline = Stroke(width = 2.25f, cap = StrokeCap.Round, join = StrokeJoin.Round)
private val arch =
    Path().apply {
        moveTo(3.2f, 26.3f)
        cubicTo(3.5f, 20.8f, 7f, 18.3f, 12.5f, 18.3f)
        cubicTo(18f, 18.3f, 21.5f, 20.8f, 21.8f, 26.3f)
        quadraticTo(12.5f, 29.3f, 3.2f, 26.3f)
        close()
    }
private val backArch =
    Path().apply {
        moveTo(22.4f, 17.1f)
        cubicTo(26.4f, 17.8f, 28.7f, 20.2f, 28.7f, 24.8f)
        lineTo(25.8f, 25.5f)
    }

private fun DrawScope.clockGlyph(ink: Color, accent: Color, t: Float) {
    val hub = Offset(16f, 17.1f)
    drawLine(ink, Offset(9f, 25f), Offset(6.9f, 28.4f), 2.4f, StrokeCap.Round)
    drawLine(ink, Offset(23f, 25f), Offset(25.1f, 28.4f), 2.4f, StrokeCap.Round)
    drawCircle(ink.copy(alpha = .1f), 10.6f, hub)
    drawCircle(ink, 10.6f, hub, style = Outline)
    drawArc(
        accent,
        194f,
        65f,
        false,
        Offset(2.5f, 2.7f),
        Size(10.1f, 10.1f),
        style = Stroke(3.2f, cap = StrokeCap.Round),
    )
    drawArc(
        accent,
        281f,
        65f,
        false,
        Offset(19.4f, 2.7f),
        Size(10.1f, 10.1f),
        style = Stroke(3.2f, cap = StrokeCap.Round),
    )
    drawLine(ink, hub, Offset(12.6f, 14.4f), 2.25f, StrokeCap.Round)
    rotate(48f * t, hub) {
        drawLine(ink, hub, Offset(16f, 10.7f), 2.25f, StrokeCap.Round)
    }
    drawCircle(accent, 1.7f, hub)
}

private val note =
    Path().apply {
        moveTo(9.2f, 5.2f)
        lineTo(22.8f, 5.2f)
        cubicTo(26.3f, 5.2f, 28.6f, 7.5f, 28.6f, 11f)
        lineTo(28.6f, 16.2f)
        cubicTo(28.6f, 19.7f, 26.3f, 22f, 22.8f, 22f)
        lineTo(14.2f, 22f)
        lineTo(8.4f, 26.9f)
        lineTo(9f, 22f)
        cubicTo(5.6f, 21.8f, 3.4f, 19.5f, 3.4f, 16.2f)
        lineTo(3.4f, 11f)
        cubicTo(3.4f, 7.5f, 5.7f, 5.2f, 9.2f, 5.2f)
        close()
    }

private fun DrawScope.bubbleGlyph(ink: Color, accent: Color, t: Float) {
    drawPath(note, ink.copy(alpha = .1f))
    drawPath(note, ink, style = Outline)
    drawLine(ink, Offset(9.4f, 11.6f), Offset(22.6f, 11.6f), 2.25f, StrokeCap.Round)
    drawLine(ink, Offset(9.4f, 15.9f), Offset(17.6f, 15.9f), 2.25f, StrokeCap.Round)
    // The small circle that stays after a bubble leaves the screen.
    drawCircle(accent, 2.6f + .5f * t, Offset(25.7f, 26.4f - 1.2f * t))
}

private fun DrawScope.calendarGlyph(ink: Color, accent: Color, t: Float) {
    val top = Offset(3.8f, 6f)
    val bounds = Size(24.4f, 22.4f)
    val corner = CornerRadius(4.7f)
    drawRoundRect(ink.copy(alpha = .09f), top, bounds, corner)
    drawRoundRect(ink, top, bounds, corner, style = Outline)
    drawLine(ink, Offset(4f, 12.9f), Offset(28f, 12.9f), 2.05f)
    for (x in listOf(10f, 22f)) drawLine(ink, Offset(x, 3f), Offset(x, 8.1f), 2.6f, StrokeCap.Round)
    scale(.86f + .14f * t, pivot = Offset(16f, 20.4f)) {
        drawLine(accent, Offset(11.5f, 20.2f), Offset(14.7f, 23.3f), 2.65f, StrokeCap.Round)
        drawLine(accent, Offset(14.7f, 23.3f), Offset(20.7f, 17.5f), 2.65f, StrokeCap.Round)
    }
}

private fun DrawScope.peopleGlyph(ink: Color, accent: Color, t: Float) {
    translate(left = -.85f + .85f * t) {
        drawArc(accent, -103f, 211f, false, Offset(16.4f, 4.3f), Size(9.5f, 9.5f), style = Outline)
        drawPath(backArch, accent, style = Outline)
    }
    drawPath(arch, ink.copy(alpha = .13f))
    drawPath(arch, ink, style = Outline)
    drawCircle(ink.copy(alpha = .13f), 4.8f, Offset(12.5f, 10.1f))
    drawCircle(ink, 4.8f, Offset(12.5f, 10.1f), style = Outline)
}

private fun DrawScope.settingsGlyph(ink: Color, accent: Color, t: Float) {
    val center = Offset(16f, 16f)
    drawCircle(ink.copy(alpha = .09f), 10.3f, center)
    drawCircle(ink, 10.3f, center, style = Outline)
    repeat(8) { side ->
        rotate(45f * side + 22.5f * t, center) {
            drawLine(ink, Offset(16f, 3.4f), Offset(16f, 5.7f), 4f, StrokeCap.Round)
        }
    }
    drawCircle(accent, 4.2f, center, style = Outline)
}
