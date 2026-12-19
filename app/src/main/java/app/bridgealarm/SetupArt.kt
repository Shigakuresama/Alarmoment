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

/** Continue the Android launch image until the first local schedule is available. */
@Composable
internal fun OpeningMark() {
    Box(Modifier.fillMaxSize().background(Ink), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.bridge_mark), null, Modifier.size(288.dp))
    }
}

/** A short damped swing settles on the exact adaptive icon. Android's animation scale applies. */
@Composable
internal fun WelcomeMark(modifier: Modifier) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(1280, easing = LinearEasing)) }
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val t = progress.value
            drawCircle(Brush.radialGradient(listOf(Color(0x995349AE), Color.Transparent)))
            val from = FastOutSlowInEasing.transform(t)
            val fade = (.84f - t).coerceAtLeast(0f)
            drawArc(
                Lavender.copy(alpha = fade),
                129f,
                from * 96f,
                false,
                Offset(size.width * .045f, size.height * .045f),
                size * .91f,
                style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round),
            )
            drawArc(
                Peach.copy(alpha = fade),
                -52f,
                from * 100f,
                false,
                Offset(size.width * .045f, size.height * .045f),
                size * .91f,
                style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round),
            )
        }
        Image(
            painterResource(R.drawable.alarmoment),
            null,
            Modifier.fillMaxSize(.81f).graphicsLayer {
                val t = progress.value
                val rest = (1f - t) * (1f - t)
                transformOrigin = TransformOrigin(.5f, .66f)
                rotationZ = (-24f * cos(5f * PI * t) * rest).toFloat()
                translationY = -size.height * .08f * rest
                alpha = (.52f + 2.3f * t).coerceAtMost(1f)
            },
        )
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
                SetupStep.OVER_APPS -> Icons.Outlined.Layers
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
