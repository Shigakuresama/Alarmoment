package app.bridgealarm

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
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
    // No shade of its own, for a card that adds one where its words are.
    clear: Boolean = false,
) {
    val scale =
        if (moving && !thumbnail)
            rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        else 0f
    Spacer(modifier.graphicsLayer().then(LandscapeLayer(face, scale, thumbnail, clear)))
}

private data class LandscapeLayer(
    val face: AlarmFace,
    val durationScale: Float,
    val thumbnail: Boolean,
    val clear: Boolean,
) : ModifierNodeElement<LandscapeNode>() {
    override fun create() = LandscapeNode(this)

    override fun update(node: LandscapeNode) = node.configure(this)
}

private class LandscapeNode(private var config: LandscapeLayer) :
    Modifier.Node(), DrawModifierNode {
    private var frame: LandscapeFrame? = null
    private var phase = 0f
    private var lastFrame = 0L
    private var pending = false
    private val main = Handler(Looper.getMainLooper())
    private val requestFrame = Runnable {
        pending = false
        if (isAttached) invalidateDraw()
    }

    // Wait for this traversal (including other views and GPU submission) to return
    // before asking for another draw. Even a slow renderer gets a quiet interval
    // between frames. On a fast display aim for one frame every ~33 ms.
    private val afterTraversal = Runnable {
        val elapsed = SystemClock.uptimeMillis() - lastFrame
        main.postDelayed(requestFrame, maxOf(16L, 31L - elapsed))
    }

    fun configure(next: LandscapeLayer) {
        if (next == config) return
        stop()
        if (next.copy(durationScale = config.durationScale) != config) {
            frame = null
            phase = 0f
        }
        config = next
    }

    override fun onDetach() {
        stop()
        frame = null
    }

    private fun stop() {
        main.removeCallbacks(afterTraversal)
        main.removeCallbacks(requestFrame)
        pending = false
        lastFrame = 0L
    }

    private fun advance() {
        if (pending || config.durationScale <= 0f) return
        val now = SystemClock.uptimeMillis()
        if (lastFrame != 0L) {
            val elapsed = now - lastFrame
            phase = (phase + elapsed / (24_000f * config.durationScale)) % 1f
        }
        lastFrame = now
        pending = true
        main.post(afterTraversal)
    }

    override fun ContentDrawScope.draw() {
        if (size.minDimension < 1f) return
        advance()
        val layer =
            frame?.takeIf { it.viewport == size }
                ?: LandscapeFrame(size, config).also { frame = it }
        layer.draw(this, phase)
    }
}

/**
 * Cache the landscape at illustration resolution. Text and controls remain at display resolution.
 */
private class LandscapeFrame(val viewport: Size, config: LandscapeLayer) {
    private val scale = minOf(1f, 1280f / viewport.maxDimension, 640f / viewport.minDimension)
    private val w = (viewport.width * scale).roundToInt().coerceAtLeast(1)
    private val h = (viewport.height * scale).roundToInt().coerceAtLeast(1)
    private val bounds = Size(w.toFloat(), h.toFloat())
    private val destination = IntSize(viewport.width.roundToInt(), viewport.height.roundToInt())
    private val art = if (config.face == AlarmFace.AURORA) Aurora(bounds) else Coast(bounds)
    private val painter = CanvasDrawScope()
    private val base = ImageBitmap(w, h)
    private val surface = ImageBitmap(w, h)
    private val canvas = Canvas(surface)
    private var last = Float.NaN

    init {
        val shade =
            if (config.thumbnail)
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
            if (!config.clear) drawRect(shade)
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
