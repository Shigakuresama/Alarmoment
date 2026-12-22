package app.bridgealarm

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import kotlin.math.ceil
import kotlin.math.roundToInt

/** One silhouette in local pixels, including on the system overlay. */
internal fun BubbleShape.path(w: Float, h: Float, radius: Float) =
    Path().apply {
        fun point(x: Float, y: Float) = lineTo(x * w, y * h)
        fun curve(x: Float, y: Float, endX: Float, endY: Float) =
            quadTo(x * w, y * h, endX * w, endY * h)
        when (this@path) {
            BubbleShape.CARD,
            BubbleShape.PILL -> {
                val r = if (this@path == BubbleShape.PILL) minOf(w, h) / 2 else radius
                addRoundRect(0f, 0f, w, h, r, r, Path.Direction.CW)
            }
            BubbleShape.SPEECH -> {
                moveTo(.12f * w, 0f)
                point(.88f, 0f)
                curve(1f, 0f, 1f, .16f)
                point(1f, .63f)
                curve(1f, .79f, .88f, .79f)
                point(.39f, .79f)
                curve(.32f, .96f, .16f, 1f)
                curve(.23f, .9f, .21f, .79f)
                point(.12f, .79f)
                curve(0f, .79f, 0f, .63f)
                point(0f, .16f)
                curve(0f, 0f, .12f, 0f)
            }
            BubbleShape.CLOUD -> {
                moveTo(.14f * w, .9f * h)
                cubicTo(-.05f * w, .9f * h, -.05f * w, .29f * h, .12f * w, .29f * h)
                curve(.16f, .01f, .34f, .13f)
                curve(.5f, -.13f, .66f, .13f)
                curve(.84f, .01f, .88f, .29f)
                cubicTo(1.05f * w, .29f * h, 1.05f * w, .9f * h, .86f * w, .9f * h)
                curve(.68f, 1.06f, .5f, .92f)
                curve(.32f, 1.06f, .14f, .9f)
            }
            BubbleShape.LEAF -> {
                moveTo(0f, h)
                curve(0f, 0f, .5f, 0f)
                point(1f, 0f)
                curve(1f, 1f, .5f, 1f)
            }
            BubbleShape.TICKET -> {
                moveTo(0f, 0f)
                point(1f, 0f)
                point(1f, .33f)
                curve(.82f, .5f, 1f, .67f)
                point(1f, 1f)
                point(0f, 1f)
                point(0f, .67f)
                curve(.18f, .5f, 0f, .33f)
                point(0f, .33f)
            }
            BubbleShape.HEXAGON -> {
                moveTo(.13f * w, 0f)
                point(.87f, 0f)
                point(1f, .5f)
                point(.87f, 1f)
                point(.13f, 1f)
                point(0f, .5f)
            }
            BubbleShape.BURST -> burst(w, h)
        }
        close()
    }

// Space the tips by distance along the rim so even a long reminder has equal teeth.
private fun Path.burst(w: Float, h: Float) {
    val short = minOf(w, h)
    if (short <= 0f) return
    val radius = short * .27f
    val rim = Path().apply { addRoundRect(0f, 0f, w, h, radius, radius, Path.Direction.CW) }
    val measure = PathMeasure(rim, true)
    val count = (measure.length / (short * .22f)).roundToInt().coerceIn(16, 128)
    val position = FloatArray(2)
    val tangent = FloatArray(2)
    val points =
        List(2 * count) { index ->
            measure.getPosTan(measure.length * index / (2 * count), position, tangent)
            val depth = if (index % 2 == 0) 0f else short * .06f
            Offset(position[0] - tangent[1] * depth, position[1] + tangent[0] * depth)
        }
    for (i in points.indices) {
        val tip = points[i]
        val before = tip + (points[(i + points.lastIndex) % points.size] - tip) * .2f
        val after = tip + (points[(i + 1) % points.size] - tip) * .2f
        if (i == 0) moveTo(before.x, before.y) else lineTo(before.x, before.y)
        quadTo(tip.x, tip.y, after.x, after.y)
    }
}

internal class BubbleOutline(private val shape: BubbleShape, private val radiusDp: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Generic(
            shape.path(size.width, size.height, radiusDp * density.density).asComposePath(),
        )
}

// Measure the content inside the safe rectangle, then grow the outline around it.
internal fun Modifier.bubbleInsets(shape: BubbleShape): Modifier =
    layout { measurable, constraints ->
        val horizontal = 1 - 2 * shape.side
        val vertical = 1 - shape.top - shape.bottom
        val child =
            measurable.measure(
                constraints.copy(
                    minWidth = 0,
                    minHeight = 0,
                    maxWidth =
                        if (constraints.hasBoundedWidth) (constraints.maxWidth * horizontal).toInt()
                        else constraints.maxWidth,
                    maxHeight =
                        if (constraints.hasBoundedHeight) (constraints.maxHeight * vertical).toInt()
                        else constraints.maxHeight,
                ),
            )
        val w = constraints.constrainWidth(ceil(child.width / horizontal).toInt())
        val h = constraints.constrainHeight(ceil(child.height / vertical).toInt())
        layout(w, h) { child.place((w - child.width) / 2, (h * shape.top).toInt()) }
    }

internal class BubbleDrawable(private val shape: BubbleShape, private val radius: Float) :
    Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var outline = Path()

    override fun onBoundsChange(bounds: Rect) {
        outline = shape.path(bounds.width().toFloat(), bounds.height().toFloat(), radius)
    }

    fun fill(color: Int, opacity: Float) {
        paint.color = color
        alpha = (opacity * 255).toInt()
    }

    override fun draw(canvas: Canvas) = canvas.drawPath(outline, paint)

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun getAlpha() = paint.alpha

    override fun setColorFilter(filter: ColorFilter?) {
        paint.colorFilter = filter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Android") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
