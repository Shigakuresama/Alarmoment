package app.bridgealarm

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlin.math.*

private val starlight = Color(0xFFFFE6A6)
private val dial = Color(0xFFFFF8ED)

/** Continue the Android launch image until the first local schedule is available. */
@Composable
internal fun OpeningMark() {
    Box(Modifier.fillMaxSize().background(Ink), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.bridge_mark), null, Modifier.size(288.dp))
    }
}

/** Draw the three parts of the launcher mark in order. The final frame is the static logo. */
@Composable
internal fun WelcomeMark(modifier: Modifier) {
    val halo = remember { Brush.radialGradient(listOf(Color(0x584D409C), Color.Transparent)) }
    val rim = remember { Stroke(6.9f, cap = StrokeCap.Round) }
    val spark = remember {
        Path().apply {
            moveTo(70f, 22f)
            cubicTo(71.6f, 31.5f, 73.5f, 33.4f, 82.8f, 35f)
            cubicTo(73.5f, 36.6f, 71.6f, 38.5f, 70f, 48f)
            cubicTo(68.4f, 38.5f, 66.5f, 36.6f, 57.2f, 35f)
            cubicTo(66.5f, 33.4f, 68.4f, 31.5f, 70f, 22f)
            close()
        }
    }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(1370, easing = LinearEasing)) }
    Canvas(modifier) {
        val t = progress.value
        val sweep = LinearOutSlowInEasing.transform((t / .68f).coerceIn(0f, 1f))
        val hands = FastOutSlowInEasing.transform(((t - .23f) / .54f).coerceIn(0f, 1f))
        val glint = LinearOutSlowInEasing.transform(((t - .57f) / .43f).coerceIn(0f, 1f))
        val scale = size.minDimension / 72f
        drawCircle(halo)
        translate(center.x - 54f * scale, center.y - 54f * scale) {
            scale(scale, scale, Offset.Zero) {
                drawArc(
                    dial,
                    -8f,
                    278f * sweep,
                    false,
                    Offset(31.7f, 33.8f),
                    Size(44.4f, 44.4f),
                    style = rim,
                )
                if (hands > 0) {
                    val pivot = Offset(52f, 63.4f)
                    fun hand(deg: Float, length: Float) {
                        val r = deg * PI.toFloat() / 180f
                        drawLine(
                            Peach,
                            pivot,
                            pivot + Offset(cos(r), sin(r)) * (length * hands),
                            6.5f,
                            StrokeCap.Round,
                        )
                    }
                    hand(-90f - 45f * hands, 11.88f)
                    hand(-90f + 39.42f * hands, 18.9f)
                }
                if (glint > 0f) {
                    val sparkle = glint + .22f * sin(PI.toFloat() * glint)
                    scale(sparkle, sparkle, Offset(70f, 35f)) {
                        drawPath(
                            spark,
                            starlight,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SunriseReveal(modifier: Modifier) {
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, tween(1250, easing = LinearOutSlowInEasing)) }
    Box(modifier.clipToBounds()) {
        Image(
            painterResource(R.drawable.sunrise),
            null,
            Modifier.fillMaxSize().graphicsLayer {
                // A single bitmap can fade directly without an offscreen compositing buffer.
                compositingStrategy = CompositingStrategy.ModulateAlpha
                translationY = size.height * .22f * (1f - rise.value)
                alpha = .3f + .7f * rise.value
            },
            alignment = BiasAlignment(.5f, 0f),
            contentScale = ContentScale.Crop,
        )
    }
}

private val stars =
    listOf(Offset(.75f, -.6f), Offset(-.8f, -.23f), Offset(-.62f, .72f), Offset(.83f, .4f))

/** Finite motion only. Animatable also observes Android's remove-animations preference. */
@Composable
internal fun SetupIllustration(step: SetupStep, modifier: Modifier) {
    val entry = remember(step) { Animatable(0f) }
    val star = remember {
        Path().apply {
            moveTo(0f, -1f)
            quadraticTo(0f, 0f, 1f, 0f)
            quadraticTo(0f, 0f, 0f, 1f)
            quadraticTo(0f, 0f, -1f, 0f)
            quadraticTo(0f, 0f, 0f, -1f)
            close()
        }
    }
    val outline = with(LocalDensity.current) { Stroke(1.4.dp.toPx()) }
    LaunchedEffect(step) { entry.animateTo(1f, tween(780, easing = LinearOutSlowInEasing)) }
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.minDimension * .48f
            val t = entry.value
            for (i in 0..2) {
                val r = (i * .21f + .53f) * radius
                drawCircle(
                    Lavender.copy(.24f - i * .064f),
                    r * (.64f + t * .36f),
                    style = outline,
                )
            }
            drawCircle(Lavender, radius * .5f)
            if (t > 0f)
                stars.forEachIndexed { index, offset ->
                    val at = center + offset * radius * (.6f + .4f * t)
                    val r = radius * (if (index == 0) .12f else .065f) * t
                    translate(at.x, at.y) {
                        scale(r, r, Offset.Zero) {
                            drawPath(star, if (offset.x > 0) starlight else Peach)
                        }
                    }
                }
        }
        Icon(
            when (step) {
                SetupStep.ALERTS -> Icons.Outlined.NotificationsActive
                SetupStep.LOCK_SCREEN -> Icons.Outlined.PhonelinkLock
                SetupStep.CALENDAR -> Icons.Outlined.CalendarMonth
                else -> Icons.Outlined.Alarm
            },
            null,
            Modifier.fillMaxSize(.27f).graphicsLayer {
                rotationZ = sin(entry.value * PI.toFloat() * 3f) * (1f - entry.value) * 27f
            },
            tint = Ink,
        )
    }
}
