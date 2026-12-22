package app.bridgealarm

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.delay

/** Whether small decorations may move. One answer for the whole list, never one per card. */
internal val LocalTwinkle = compositionLocalOf { false }

/** The AI writes what this alarm asks a person to type, a new phrase for every ring. */
@Composable
internal fun aiPhrasing(a: MainActivity, alarm: Alarm, rule: Source?): Boolean =
    newPhrases(a) && alarm.smartTitle(rule) != null

/** The challenge in a card's corner. Small stars twinkle beside it while the AI writes its phrases. */
@Composable
internal fun ChallengeMark(alarm: Alarm, ai: Boolean, size: Dp = 42.dp) {
    val name = alarm.challengeName(ai)
    Box(Modifier.size(size).semantics { contentDescription = name }) {
        val art = if (alarm.friend) Artwork.LOCK else alarm.task.art
        if (ai) {
            Illustration(art, Modifier.align(Alignment.BottomStart).size(size * .88f))
            AiStars(Modifier.align(Alignment.TopEnd).size(size * .52f))
        } else Illustration(art, Modifier.size(size))
    }
}

/** Place and size inside the corner, and when each star takes its turn. */
private class Star(val x: Float, val y: Float, val radius: Float, val turn: Float)

private val stars =
    listOf(Star(.62f, .42f, .36f, 0f), Star(.20f, .22f, .19f, .22f), Star(.26f, .80f, .16f, .44f))

private const val REST = 3_500L
private const val TWINKLE = 1_500

/** Three stars that brighten in turn, then rest. Only the drawing repeats, never the layout. */
@Composable
internal fun AiStars(modifier: Modifier) {
    val moving = LocalTwinkle.current
    val turn = remember { Animatable(0f) }
    LaunchedEffect(moving) {
        turn.snapTo(0f)
        while (moving) {
            delay(REST)
            turn.animateTo(1f, tween(TWINKLE, easing = LinearEasing))
            turn.snapTo(0f)
        }
    }
    val fill = Color(0xffFFD66B)
    val edge = Color(0xff4A3A8C)
    Canvas(modifier) {
        for (star in stars) {
            val wave = twinkle(turn.value, star.turn)
            drawStar(star, 1f + .34f * wave, fill, edge)
        }
    }
}

/** How bright one star is, from 0 to 1. Each lights for a little over half of the [phase]. */
internal fun twinkle(phase: Float, turn: Float): Float =
    sin(PI * ((phase - turn) / .56f).coerceIn(0f, 1f)).toFloat()

private fun DrawScope.drawStar(star: Star, scale: Float, fill: Color, edge: Color) {
    val r = size.minDimension * star.radius * scale
    val center = Offset(size.width * star.x, size.height * star.y)
    val waist = r * .16f
    val path =
        Path().apply {
            moveTo(center.x, center.y - r)
            quadraticTo(center.x + waist, center.y - waist, center.x + r, center.y)
            quadraticTo(center.x + waist, center.y + waist, center.x, center.y + r)
            quadraticTo(center.x - waist, center.y + waist, center.x - r, center.y)
            quadraticTo(center.x - waist, center.y - waist, center.x, center.y - r)
            close()
        }
    // The dark edge keeps the stars visible on a light card.
    drawPath(path, edge, style = Stroke(1.6f.dp.toPx()))
    drawPath(path, fill)
}
