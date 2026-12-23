package app.bridgealarm

import android.animation.ValueAnimator
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.PI
import kotlin.math.sin

private val dawnColors =
    listOf(Color(0xff583692), Color(0xff126477), Color(0xff934564), Color(0xff583692))

internal fun BubbleColor.tint(phase: Float = 0f) =
    when (this) {
        BubbleColor.NIGHT -> Ink
        BubbleColor.OCEAN -> Color(0xff104D78)
        BubbleColor.BERRY -> Color(0xff872556)
        BubbleColor.FOREST -> Color(0xff116047)
        BubbleColor.SUNSET -> Color(0xff9A401F)
        BubbleColor.AURORA -> {
            val position = phase.coerceIn(0f, 1f) * 3
            val index = position.toInt().coerceAtMost(2)
            lerp(dawnColors[index], dawnColors[index + 1], position - index)
        }
    }

internal fun pulseScale(phase: Float) = .955f + .045f * sin(phase * 6 * PI).toFloat()

@Composable
internal fun bubblePhase(rule: BubbleRule, animated: Boolean): Float {
    if (
        !animated ||
            !ValueAnimator.areAnimatorsEnabled() ||
            (rule.color != BubbleColor.AURORA &&
                rule.effect != BubbleEffect.PULSE &&
                rule.effect != BubbleEffect.SHIMMER)
    )
        return 0f
    val cycle = rememberInfiniteTransition(label = "Reminder effects")
    return cycle
        .animateFloat(
            0f,
            1f,
            infiniteRepeatable(tween(rule.cycleMillis, easing = LinearEasing)),
            label = "Reminder phase",
        )
        .value
}

/** The moving preview has a bounded viewport. Fit all lines before drawing its effects. */
@Composable
internal fun MovingText(rule: BubbleRule, phase: Float, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val measure = rememberTextMeasurer()
        val base =
            type.bodyLarge.copy(fontFamily = rule.font.family(), fontWeight = FontWeight.Bold)
        val size =
            remember(measure, constraints, rule.size, base, rule.text) {
                (rule.size.sp downTo 3).firstOrNull { sp ->
                    val style = base.copy(fontSize = sp.sp, lineHeight = (sp + minOf(6, sp / 2)).sp)
                    !measure.measure(rule.text, style, constraints = constraints).hasVisualOverflow
                } ?: 3
            }
        BubbleText(rule, phase, fontSp = size)
    }
}

@Composable
internal fun BubbleText(
    rule: BubbleRule,
    phase: Float,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    fontSp: Int = rule.size.sp,
) {
    val glow = rule.effect == BubbleEffect.GLOW
    val shimmer = rule.effect == BubbleEffect.SHIMMER
    val stripe = (phase * 2f % 1f) * 1300f - 350f
    val brush =
        if (shimmer)
            Brush.linearGradient(
                listOf(Color.White, Color(0xFFFFD895), Color.White),
                Offset(stripe, 0f),
                Offset(stripe + 285f, 80f),
            )
        else null
    val letters =
        type.bodyLarge.copy(
            fontFamily = rule.font.family(),
            fontWeight = FontWeight.Bold,
            fontSize = fontSp.sp,
            lineHeight = (fontSp + minOf(6, fontSp / 2)).sp,
        )
    Box(
        modifier.graphicsLayer {
            // Composite the outline, shadow and fill together. The surface and controls stay
            // independent.
            alpha = rule.textAlpha
            if (rule.effect == BubbleEffect.PULSE && ValueAnimator.areAnimatorsEnabled()) {
                scaleX = pulseScale(phase)
                scaleY = scaleX
            }
        },
    ) {
        // Keep the edges distinct over light wallpaper and transparent backgrounds.
        if (rule.opacity < 85) {
            val width = with(LocalDensity.current) { 2.5.dp.toPx() }
            Text(
                rule.text,
                Modifier.clearAndSetSemantics {},
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
                style =
                    letters.copy(
                        color = Color(0xff171631),
                        drawStyle = Stroke(width, join = StrokeJoin.Round),
                    ),
            )
        }
        Text(
            rule.text,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            style =
                letters.copy(
                    brush = brush ?: SolidColor(if (glow) Color(0xffFFF3B5) else Color.White),
                    shadow =
                        if (glow) Shadow(Color(0xffFF8C52), blurRadius = 15f)
                        else Shadow(Color.Black, blurRadius = 5f),
                ),
        )
    }
}

internal fun BubbleRule.surfaceTint(phase: Float) =
    color.tint(phase).copy(alpha = opacity.coerceIn(25, 100) / 100f)

@Composable
internal fun BubbleRule.lightFrame(animated: Boolean): BubbleRule {
    if (light == BubbleLight.OFF) return this
    if (!animated || !ValueAnimator.areAnimatorsEnabled()) return lit(0, false)
    var elapsed by remember(intervalMs, light) { mutableLongStateOf(0L) }
    LaunchedEffect(intervalMs, light) {
        val start = withFrameMillis { it }
        while (ValueAnimator.areAnimatorsEnabled()) withInfiniteAnimationFrameMillis {
            elapsed = it - start
        }
        elapsed = 0L
    }
    return lit(elapsed, true)
}

@Composable
internal fun BubbleSwatch(
    original: BubbleRule,
    animated: Boolean = false,
    compact: Boolean = false,
) {
    val rule = original.lightFrame(animated)
    val phase = bubblePhase(rule, animated)
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(21.dp)).background(Ink),
        contentAlignment = Alignment.Center,
    ) {
        // The patterned background makes changes in opacity visible in either system theme.
        Image(
            painterResource(R.drawable.sunrise),
            null,
            Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
        )
        Box(Modifier.matchParentSize().background(Ink.copy(alpha = .22f)))
        Surface(
            modifier =
                Modifier.padding(
                    horizontal = 14.dp,
                    vertical = if (animated && !compact) 20.dp else 10.dp,
                ),
            color = rule.surfaceTint(phase),
            shape = BubbleOutline(rule.shape, 24f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = .36f)),
        ) {
            BubbleText(
                rule,
                phase,
                Modifier.bubbleInsets(rule.shape)
                    .padding(
                        horizontal = if (rule.shape == BubbleShape.CARD) 18.dp else 6.dp,
                        vertical = if (compact) 8.dp else 12.dp,
                    ),
                maxLines =
                    when {
                        !animated -> Int.MAX_VALUE
                        compact || LocalDensity.current.fontScale > 1.3f -> 1
                        else -> 2
                    },
            )
        }
    }
}

@Composable
internal fun ColorChoices(color: BubbleColor, pick: (BubbleColor) -> Unit) {
    Text(tr("Color", "Color") + " · " + color.label(), style = type.titleMedium)
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for (shade in BubbleColor.entries) {
            val name = shade.label()
            val brush =
                if (shade == BubbleColor.AURORA) Brush.sweepGradient(dawnColors)
                else SolidColor(shade.tint())
            Box(
                Modifier.size(49.dp)
                    .clip(CircleShape)
                    .selectable(shade == color, role = Role.RadioButton) { pick(shade) }
                    .semantics { contentDescription = name }
                    .padding(4.dp)
                    .background(brush, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (shade == color) Icon(Icons.Outlined.Check, null, tint = Color.White)
            }
        }
    }
    PlainButton({ pick(BubbleColor.AURORA) }) {
        Text(tr("Cycle through colors", "Alternar colores"))
    }
}
