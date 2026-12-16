package app.bridgealarm

import android.animation.ValueAnimator
import android.view.animation.LinearInterpolator
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.roundToInt

/**
 * Invalidate only the drawing layer. The clock, keypad and challenge stay out of the frame loop.
 */
@Composable
internal fun SceneLandscape(
    face: AlarmFace,
    modifier: Modifier,
    moving: Boolean,
    thumbnail: Boolean,
) {
    Spacer(modifier.graphicsLayer().then(LandscapeLayer(face, moving, thumbnail)))
}

private data class LandscapeLayer(
    val face: AlarmFace,
    val moving: Boolean,
    val thumbnail: Boolean,
) : ModifierNodeElement<LandscapeNode>() {
    override fun create() = LandscapeNode(this)

    override fun update(node: LandscapeNode) = node.configure(this)
}

private class LandscapeNode(private var config: LandscapeLayer) :
    Modifier.Node(), DrawModifierNode {
    private var frame: LandscapeFrame? = null
    private var phase = 0f
    private var clock: ValueAnimator? = null

    override fun onAttach() = animate()

    fun configure(next: LandscapeLayer) {
        if (next.face != config.face || next.thumbnail != config.thumbnail) {
            frame = null
            phase = 0f
        }
        config = next
        if (isAttached) animate()
    }

    override fun onDetach() {
        stop()
        frame = null
    }

    private fun stop() {
        clock?.removeAllUpdateListeners()
        clock?.cancel()
        clock = null
    }

    private fun animate() {
        stop()
        if (!config.moving || config.thumbnail) return
        val offset = phase
        var last = -100L
        clock =
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 24_000
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    // Slow scenery needs at most 30 different frames per second.
                    val now = it.currentPlayTime
                    if (now - last >= 31L || now < last) {
                        phase = (offset + it.animatedFraction) % 1f
                        last = now
                        invalidateDraw()
                    }
                }
                start()
            }
    }

    override fun ContentDrawScope.draw() {
        if (size.minDimension < 1f) return
        val layer =
            frame?.takeIf { it.viewport == size }
                ?: LandscapeFrame(size, config.face, config.thumbnail).also { frame = it }
        layer.draw(this, phase)
    }
}

/**
 * Cache the landscape at illustration resolution. Text and controls remain at display resolution.
 */
private class LandscapeFrame(val viewport: Size, face: AlarmFace, thumbnail: Boolean) {
    private val scale = minOf(1f, 1280f / viewport.maxDimension, 640f / viewport.minDimension)
    private val w = (viewport.width * scale).roundToInt().coerceAtLeast(1)
    private val h = (viewport.height * scale).roundToInt().coerceAtLeast(1)
    private val bounds = Size(w.toFloat(), h.toFloat())
    private val destination = IntSize(viewport.width.roundToInt(), viewport.height.roundToInt())
    private val art = if (face == AlarmFace.AURORA) Aurora(bounds) else Coast(bounds)
    private val painter = CanvasDrawScope()
    private val base = ImageBitmap(w, h)
    private val surface = ImageBitmap(w, h)
    private val canvas = Canvas(surface)
    private var last = Float.NaN

    init {
        val shade =
            if (thumbnail)
                Brush.verticalGradient(
                    0f to Ink.copy(.08f),
                    .5f to Ink.copy(.55f),
                    1f to Ink.copy(.18f),
                )
            else
                Brush.verticalGradient(
                    0f to Ink.copy(.58f),
                    .15f to Ink.copy(.31f),
                    .26f to Ink.copy(.02f),
                    .48f to Ink.copy(.04f),
                    .67f to Ink.copy(.68f),
                    1f to Ink.copy(.96f),
                )
        painter.draw(Density(1f), LayoutDirection.Ltr, Canvas(base), bounds) {
            art.still(this)
            drawRect(shade)
        }
    }

    fun draw(scope: DrawScope, phase: Float) {
        if (phase != last) {
            painter.draw(Density(1f), LayoutDirection.Ltr, canvas, bounds) {
                drawImage(base)
                art.movement(this, phase * (2 * PI).toFloat())
            }
            last = phase
        }
        with(scope) { drawImage(surface, dstSize = destination, filterQuality = FilterQuality.Low) }
    }
}
