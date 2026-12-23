package app.bridgealarm

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.cos
import kotlin.math.sin

internal val CoastSky = Color(0xFF261B57)

/** Sunset over a headland. Waves travel toward the shore while gulls ride the breeze. */
internal class Coast(size: Size) : LandscapeArt(size) {
    private val sky =
        Brush.verticalGradient(
            0f to CoastSky,
            .15f to Color(0xFF503D85),
            .30f to Color(0xFFC55F83),
            .395f to Color(0xFFFF9563),
            .47f to Color(0xFFFFC576),
            1f to Ink,
        )
    private val sun = at(.35f, .402f)
    private val amber = Color(0xFFFFEBAC)
    private val halo =
        Brush.radialGradient(
            listOf(Color(0x7CFFDD6F), Color.Transparent),
            sun,
            .38f * unit,
        )
    private val sea =
        Brush.verticalGradient(
            listOf(Color(0xFFE88479), Color(0xFF695598), Color(0xFF211D54)),
            .438f * h,
            .67f * h,
        )
    private val distant =
        polygon(
            0f,
            .372f,
            .048f,
            .385f,
            .108f,
            .415f,
            .183f,
            .422f,
            .239f,
            .438f,
            0f,
            .44f,
        )
    private val headland =
        polygon(
            1f,
            .32f,
            .936f,
            .342f,
            .88f,
            .366f,
            .79f,
            .378f,
            .766f,
            .396f,
            .679f,
            .408f,
            .639f,
            .43f,
            .515f,
            .44f,
            1f,
            .44f,
        )
    private val cliff =
        polygon(
            1f,
            .367f,
            .86f,
            .377f,
            .74f,
            .388f,
            .716f,
            .398f,
            .688f,
            .401f,
            .69f,
            .431f,
            .638f,
            .438f,
            .621f,
            .451f,
            .802f,
            .469f,
            .82f,
            .475f,
            1f,
            .482f,
        )
    private val shadows =
        polygon(
            1f,
            .398f,
            .95f,
            .403f,
            .938f,
            .423f,
            .818f,
            .448f,
            .83f,
            .456f,
            .738f,
            .463f,
            .65f,
            .462f,
            .612f,
            .476f,
            .901f,
            .498f,
            1f,
            .495f,
        )
    private val lighthouse = at(.787f, .39f)
    private val lamp = lighthouse - Offset(0f, .15f * unit)
    private val ivory = Color(0xFFFFD6A3)
    private val dark = Color(0xFF282150)
    private val lampGlow =
        Brush.radialGradient(
            listOf(Color(0xFFFFDB75), Color.Transparent),
            lamp,
            .082f * unit,
        )
    private val tower =
        Path().apply {
            val x = lighthouse.x
            val y = lighthouse.y
            moveTo(x - .034f * unit, y)
            lineTo(x - .018f * unit, y - .134f * unit)
            lineTo(x + .018f * unit, y - .134f * unit)
            lineTo(x + .034f * unit, y)
            close()
        }
    private val roof =
        Path().apply {
            moveTo(lamp.x - .039f * unit, lamp.y - .016f * unit)
            lineTo(lamp.x, lamp.y - .047f * unit)
            lineTo(lamp.x + .039f * unit, lamp.y - .016f * unit)
            close()
        }
    private val bird = Path()
    private val wave = Path()
    private val streak = Stroke(width = unit * .0024f, cap = StrokeCap.Round)

    private fun DrawScope.beacon() {
        drawPath(tower, ivory)
        drawLine(
            Color(0xFFB74759),
            lighthouse - Offset(.025f * unit, .075f * unit),
            lighthouse + Offset(.025f * unit, -.075f * unit),
            .028f * unit,
        )
        for (i in 0..1) {
            val origin = lighthouse - Offset(0f, (.02f + .077f * i) * unit)
            drawLine(dark, origin, origin - Offset(0f, .012f * unit), unit * .008f, StrokeCap.Round)
        }
        drawLine(
            dark,
            lamp - Offset(.022f * unit, 0f),
            lamp + Offset(.022f * unit, 0f),
            .038f * unit,
        )
        drawLine(
            dark,
            lamp + Offset(-.036f * unit, .019f * unit),
            lamp + Offset(.036f * unit, .019f * unit),
            .009f * unit,
        )
        drawPath(roof, dark)
        drawCircle(Color(0xFFFFF3C5), unit * .012f, lamp)
    }

    private fun DrawScope.gulls(phase: Float) {
        for (i in 0..2) {
            val x = (.19f + .107f * i + .071f * cos(phase + .45f * i)) * w
            val y = (.305f - .013f * i + .009f * sin(phase * 2f + i * 4f)) * h
            val wing = (.029f - .004f * i) * unit
            val rise = wing * (.48f + .24f * sin(phase * 6f + 3.6f * i))
            bird.reset()
            bird.moveTo(x - wing, y - rise)
            bird.quadraticTo(x - wing * .41f, y - rise * 1.15f, x, y)
            bird.quadraticTo(x + wing * .3f, y - rise * 1.27f, x + wing, y - rise * 1.12f)
            drawPath(bird, dark.copy(.79f), style = Stroke(wing * .11f, cap = StrokeCap.Round))
        }
    }

    override fun still(scope: DrawScope) =
        with(scope) {
            drawRect(sky)
            drawRect(halo)
            drawCircle(amber.copy(.21f), .126f * unit, sun)
            drawCircle(amber, .107f * unit, sun)
            drawPath(distant, Color(0xFFAB577A))
            drawPath(headland, Color(0xFF8E4B7E))
            drawRect(sea, topLeft = at(0f, .438f))
            // The headland is in front of the water. Paint it after the waves.
        }

    override fun movement(scope: DrawScope, phase: Float) =
        with(scope) {
            for (i in 0..6) {
                val x = ((i * .379f) % 1f + .07f * sin(phase + i)) * w
                val y = (.295f + .018f * i) * h
                val span = (.059f + .049f * sin(.92f * i)) * unit
                drawLine(
                    ivory.copy(.25f),
                    Offset(x - span, y),
                    Offset(x + span, y),
                    unit * .005f,
                    StrokeCap.Round,
                )
            }
            gulls(phase)
            sparkles(.35f, .438f, amber, phase)
            for (layer in 1..8) {
                val offset = .44f + layer * layer * .0037f
                val angle = phase * (1 + layer % 3) + 1.7f * layer
                wave.reset()
                for (i in 0..48) {
                    val x = i / 48f
                    val drift =
                        sin(x * 9.6f + angle) * .0012f + cos(x * 17f - phase * 2f + layer) * .0008f
                    val point = at(x, offset + layer * drift)
                    if (i == 0) wave.moveTo(point.x, point.y) else wave.lineTo(point.x, point.y)
                }
                drawPath(wave, ivory.copy(.20f), style = streak)
            }
            beacon()
            drawPath(cliff, Color(0xFF463469))
            drawPath(shadows, dark)
            drawRect(
                lampGlow,
                topLeft = lamp - Offset(unit * .09f, unit * .09f),
                size = Size(unit * .18f, unit * .18f),
                alpha = .69f + .2f * cos(phase * 3),
            )
        }
}
