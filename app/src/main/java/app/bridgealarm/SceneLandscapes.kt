package app.bridgealarm

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.sin

/** Geometry and brushes are built once per viewport, including for the still picker tiles. */
internal abstract class LandscapeArt(size: Size) {
    protected val w = size.width.coerceAtLeast(1f)
    protected val h = size.height.coerceAtLeast(1f)
    protected val unit = minOf(w, h * .92f)

    protected fun at(x: Float, y: Float) = Offset(x * w, y * h)

    protected fun polygon(vararg pairs: Float) =
        Path().apply {
            moveTo(pairs[0] * w, pairs[1] * h)
            for (i in 2 until pairs.size step 2) lineTo(pairs[i] * w, pairs[i + 1] * h)
            close()
        }

    protected fun DrawScope.sparkles(centerX: Float, y: Float, shade: Color, phase: Float) {
        for (i in 1..38) {
            val depth = i / 38f
            val t = i * 4.82f + phase * (2 + i % 3)
            val x = w * centerX + (.021f + depth * .21f) * unit * sin(i * 1.83f + phase)
            val top = h * (y + depth * .21f) + unit * .0017f * sin(t)
            val length = unit * (.004f + depth * .032f) * (1.4f + .5f * sin(t))
            drawLine(
                shade.copy(alpha = (.27f + .11f * sin(t)) * (1 - depth)),
                Offset(x - length, top),
                Offset(x + length, top),
                unit * (.0012f + depth * .003f),
                StrokeCap.Round,
            )
        }
    }

    abstract fun still(scope: DrawScope)

    abstract fun movement(scope: DrawScope, phase: Float)
}
