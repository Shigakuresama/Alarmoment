package app.bridgealarm

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.sin

internal val AuroraSky = Color(0xFF080E38)

/** Curtains of light, a snow line and their reflection. The sky loops every 24 seconds. */
internal class Aurora(size: Size) : LandscapeArt(size) {
    private val sky =
        Brush.verticalGradient(
            0f to AuroraSky,
            .19f to Color(0xFF171D5C),
            .35f to Color(0xFF144F75),
            .46f to Color(0xFF7A81AE),
            .5f to Color(0xFF243165),
            1f to Ink,
        )
    private val moon = at(.74f, .304f)
    private val halo =
        Brush.radialGradient(
            listOf(Color(0x65E0E8FF), Color.Transparent),
            moon,
            .19f * unit,
        )
    private val lake =
        Brush.verticalGradient(
            listOf(Color(0xFF568899), Color(0xFF273671), Color(0xFF121939)),
            .459f * h,
            .69f * h,
        )
    private val stars =
        List(85) { i ->
            at(((i * 137 + 13) % 89) / 89f, .045f + .35f * ((i * i * 71 + 43) % 139) / 139)
        }

    private val back =
        polygon(
            0f,
            .39f,
            .08f,
            .403f,
            .28f,
            .354f,
            .35f,
            .393f,
            .39f,
            .389f,
            .46f,
            .417f,
            .58f,
            .385f,
            .63f,
            .396f,
            .76f,
            .37f,
            .88f,
            .404f,
            1f,
            .38f,
            1f,
            .46f,
            0f,
            .46f,
        )
    private val snow =
        polygon(
            .16f,
            .384f,
            .28f,
            .354f,
            .35f,
            .393f,
            .284f,
            .373f,
            .25f,
            .389f,
            .257f,
            .373f,
            .21f,
            .385f,
            .222f,
            .375f,
        )
    private val secondSnow =
        polygon(
            .65f,
            .392f,
            .76f,
            .37f,
            .88f,
            .404f,
            .766f,
            .383f,
            .744f,
            .392f,
            .731f,
            .382f,
        )
    private val front =
        polygon(
            0f,
            .374f,
            .13f,
            .388f,
            .23f,
            .42f,
            .278f,
            .414f,
            .45f,
            .438f,
            .57f,
            .431f,
            .65f,
            .413f,
            .725f,
            .42f,
            .86f,
            .385f,
            1f,
            .354f,
            1f,
            .46f,
            0f,
            .46f,
        )
    private val islets =
        polygon(
            0f,
            .42f,
            .19f,
            .445f,
            .25f,
            .44f,
            .365f,
            .457f,
            .517f,
            .46f,
            .738f,
            .451f,
            .91f,
            .423f,
            1f,
            .413f,
            1f,
            .46f,
            0f,
            .46f,
        )
    private val shore =
        polygon(
            0f,
            .423f,
            .135f,
            .466f,
            .333f,
            .485f,
            .266f,
            .495f,
            .293f,
            .5f,
            0f,
            .54f,
        )
    private val forest =
        Path().apply {
            for (i in 0..34) {
                val x = (i * .0087f - .01f) * w
                val base = (.446f + .04f * i / 34) * h
                val tree = (.052f * (1 - i / 35f) + .012f) * unit * (.95f + .4f * sin(i * 3.9f))
                moveTo(x, base - tree)
                lineTo(x + tree * .19f, base)
                lineTo(x - tree * .19f, base)
                close()
            }
        }
    private val mint = Color(0xFF72F9CD)
    private val ice = Color(0xFFF2F5DD)
    private val light =
        Brush.verticalGradient(
            .144f to Color.Transparent,
            .27f to Color(0x407B69ED),
            .35f to Color(0x754CEAC4),
            .403f to Color.Transparent,
        )
    private val ribbon = Path()
    private val reflection =
        Brush.radialGradient(
            listOf(Color(0x7659E2BE), Color.Transparent),
            at(.645f, .455f),
            unit * .33f,
        )

    override fun still(scope: DrawScope) =
        with(scope) {
            drawRect(sky)
            for ((i, point) in stars.withIndex()) {
                val alpha = .38f + .22f * sin(i.toFloat())
                val radius = if (i % 5 == 0) unit * .0026f else unit * .0013f
                drawCircle(ice.copy(alpha = alpha), radius, point)
                if (i % 9 == 0) {
                    val d = unit * .006f
                    drawLine(
                        ice.copy(alpha = alpha),
                        point - Offset(d, 0f),
                        point + Offset(d, 0f),
                        unit * .0012f,
                    )
                    drawLine(
                        ice.copy(alpha = alpha),
                        point - Offset(0f, d),
                        point + Offset(0f, d),
                        unit * .0012f,
                    )
                }
            }
            drawRect(halo)
            drawCircle(ice, unit * .049f, moon)
            drawCircle(Color(0xFF315682), unit * .045f, moon + Offset(unit * .023f, -unit * .015f))
            drawPath(back, Color(0xFF4B548E))
            drawPath(snow, Color(0xFF9FB8D8))
            drawPath(secondSnow, Color(0xFF93A2C9))
            drawPath(front, Color(0xFF303E71))
            drawPath(islets, Color(0xFF142951))
            drawRect(lake, topLeft = at(0f, .459f))
            drawRect(reflection, topLeft = at(0f, .459f))
            drawPath(shore, Color(0xFF101F44))
            drawPath(forest, Color(0xFF101F44))
        }

    override fun movement(scope: DrawScope, phase: Float) =
        with(scope) {
            for (band in 0..2) {
                ribbon.reset()
                ribbon.moveTo(0f, .095f * h)
                var last = Offset.Zero
                for (i in 0..64) {
                    val x = i / 64f
                    val y =
                        .297f +
                            band * .022f +
                            sin(6.2f * x + phase + band) * .036f +
                            sin(13.7f * x + band * 2.1f - phase * 2f) * .012f
                    val base = at(x, y)
                    ribbon.lineTo(base.x, base.y)
                    val glow = .11f + .06f * sin(x * 23f + phase + band)
                    if (i > 0)
                        drawLine(mint.copy(alpha = glow), last, base, unit * .004f, StrokeCap.Round)
                    last = base
                    if (i % 2 == 0) {
                        val length = unit * (.055f + .041f * sin(8f * x + phase * 2 + i * .43f))
                        drawLine(
                            mint.copy(alpha = glow * .38f),
                            base,
                            base - Offset(-length * .12f, length),
                            unit * .005f,
                        )
                    }
                }
                ribbon.lineTo(w, .095f * h)
                ribbon.close()
                drawPath(ribbon, light, alpha = .74f)
            }
            sparkles(.69f, .46f, mint, phase)
        }
}
