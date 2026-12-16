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
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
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
            infiniteRepeatable(tween(7200, easing = LinearEasing)),
            label = "Reminder phase",
        )
        .value
}

@Composable
internal fun BubbleText(rule: BubbleRule, phase: Float, modifier: Modifier = Modifier) {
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
    Text(
        rule.text,
        modifier.graphicsLayer {
            if (rule.effect == BubbleEffect.PULSE) {
                scaleX = pulseScale(phase)
                scaleY = scaleX
            }
        },
        fontFamily = rule.font.family(),
        fontWeight = FontWeight.Bold,
        fontSize = rule.size.sp.sp,
        lineHeight = (rule.size.sp + 6).sp,
        style =
            type.bodyLarge.copy(
                brush = brush ?: SolidColor(if (glow) Color(0xffFFF3B5) else Color.White),
                shadow =
                    if (glow) Shadow(Color(0xffFF8C52), blurRadius = 15f)
                    else Shadow(Color.Black, blurRadius = 5f),
            ),
    )
}

@Composable
internal fun BubbleSwatch(rule: BubbleRule, animated: Boolean = false) {
    val phase = bubblePhase(rule, animated)
    Surface(
        color = rule.color.tint(phase).copy(alpha = rule.opacity / 100f),
        shape = RoundedCornerShape(24.dp),
    ) {
        BubbleText(rule, phase, Modifier.padding(horizontal = 18.dp, vertical = 12.dp))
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
    TextButton({ pick(BubbleColor.AURORA) }) {
        Text(tr("Cycle through colors", "Alternar colores"))
    }
}
