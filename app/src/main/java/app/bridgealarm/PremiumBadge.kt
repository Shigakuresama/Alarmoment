package app.bridgealarm

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

internal data class PremiumPalette(
    val gradient: List<Color>,
    val border: Color,
    val content: Color,
    val ring: List<Color>,
    val sheen: Color,
)

internal fun premiumPalette(dark: Boolean): PremiumPalette =
    if (dark)
        PremiumPalette(
            gradient = listOf(Color(0xFFF7D774), Color(0xFFEBB434), Color(0xFFD48B1F)),
            border = Color(0xFFFFF0B8).copy(alpha = 0.65f),
            content = Color(0xFF261306),
            ring =
                listOf(
                    Color(0xFFFFE999),
                    Color(0xFFF5BA32),
                    Color(0xFFD9881C),
                    Color(0xFFF9D45C),
                    Color(0xFFFFE999),
                ),
            sheen = Color.White.copy(alpha = 0.36f),
        )
    else
        PremiumPalette(
            gradient = listOf(Color(0xFFFFE699), Color(0xFFF7C648), Color(0xFFE89B2D)),
            border = Color(0xFFB87314),
            content = Color(0xFF2E170A),
            ring =
                listOf(
                    Color(0xFFFFE999),
                    Color(0xFFF5BA32),
                    Color(0xFFD9881C),
                    Color(0xFFF9D45C),
                    Color(0xFFFFE999),
                ),
            sheen = Color.White.copy(alpha = 0.45f),
        )

internal fun premiumShineAllowed(animatorsEnabled: Boolean): Boolean = animatorsEnabled

/**
 * Warm gold badge with a glossy sticker crown marking Premium accounts. Runs a single soft sheen
 * sweep when it appears unless system animations are turned off.
 */
@Composable
internal fun PremiumBadge(
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val palette = premiumPalette(isSystemInDarkTheme())
    val shape = RoundedCornerShape(50)
    val label = tr("Premium", "Premium")
    val shine = remember { Animatable(-0.6f) }
    val animate = !compact && premiumShineAllowed(ValueAnimator.areAnimatorsEnabled())
    LaunchedEffect(animate) {
        if (animate) {
            delay(160L)
            shine.animateTo(1.6f, tween(durationMillis = 750, easing = FastOutSlowInEasing))
        }
    }
    val horizontalPad = if (compact) 8.dp else 11.dp
    val verticalPad = if (compact) 3.dp else 5.dp
    val crownSize = if (compact) 14.dp else 18.dp
    val textStyle = if (compact) type.labelMedium else type.labelLarge
    Box(
        modifier
            .clip(shape)
            .background(Brush.linearGradient(palette.gradient), shape)
            .border(if (compact) 1.dp else 1.25.dp, palette.border, shape)
            .drawWithContent {
                drawContent()
                val progress = shine.value
                if (animate && progress in -0.5f..1.5f) {
                    val band = size.width * 0.42f
                    val centerX = size.width * progress
                    drawRect(
                        brush =
                            Brush.linearGradient(
                                colors =
                                    listOf(Color.Transparent, palette.sheen, Color.Transparent),
                                start = Offset(centerX - band, 0f),
                                end = Offset(centerX + band, size.height),
                            ),
                    )
                }
            }
            .semantics(mergeDescendants = true) { contentDescription = label }
            .padding(horizontal = horizontalPad, vertical = verticalPad),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
        ) {
            PremiumCrown(Modifier.size(crownSize))
            Text(
                label,
                color = palette.content,
                style = textStyle,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

/** Compact gold crown badge for tight rows that highlight a Premium feature. */
@Composable
internal fun CompactPremiumBadge(modifier: Modifier = Modifier) {
    PremiumBadge(modifier = modifier, compact = true)
}

/** Frames an account photo or monogram with a seamless warm gold ring. */
@Composable
internal fun PremiumAvatarRing(
    modifier: Modifier = Modifier,
    ringWidth: Dp = 2.5.dp,
    gap: Dp = 1.5.dp,
    content: @Composable () -> Unit,
) {
    val palette = premiumPalette(isSystemInDarkTheme())
    Box(
        modifier
            .clip(CircleShape)
            .background(Brush.sweepGradient(palette.ring), CircleShape)
            .padding(ringWidth)
            .background(colors.background, CircleShape)
            .padding(gap)
            .clip(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** Sticker-style golden crown with dark plum outline and a centered purple gem. */
@Composable
private fun PremiumCrown(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val plum = Color(0xFF4A2142)
        val stroke = (size.minDimension * 0.085f).coerceAtLeast(1f)
        val body =
            Path().apply {
                moveTo(w * 0.14f, h * 0.78f)
                lineTo(w * 0.08f, h * 0.34f)
                lineTo(w * 0.34f, h * 0.54f)
                lineTo(w * 0.50f, h * 0.22f)
                lineTo(w * 0.66f, h * 0.54f)
                lineTo(w * 0.92f, h * 0.34f)
                lineTo(w * 0.86f, h * 0.78f)
                close()
            }
        drawPath(
            body,
            Brush.verticalGradient(listOf(Color(0xFFFFEC9E), Color(0xFFF6BE39), Color(0xFFDE8E22))),
        )
        drawPath(
            body,
            plum,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        // Base band
        drawLine(
            plum,
            Offset(w * 0.15f, h * 0.68f),
            Offset(w * 0.85f, h * 0.68f),
            strokeWidth = stroke * 0.85f,
            cap = StrokeCap.Round,
        )
        // Tip pearls
        val pearlRadius = w * 0.075f
        for (center in
            listOf(Offset(w * 0.09f, h * 0.31f), Offset(w * 0.50f, h * 0.19f), Offset(w * 0.91f, h * 0.31f))) {
            drawCircle(Color(0xFFFFF2B8), pearlRadius, center)
            drawCircle(plum, pearlRadius, center, style = Stroke(stroke * 0.85f))
        }
        // Faceted purple gem centered on the crown
        val gem =
            Path().apply {
                moveTo(w * 0.50f, h * 0.43f)
                lineTo(w * 0.60f, h * 0.55f)
                lineTo(w * 0.50f, h * 0.67f)
                lineTo(w * 0.40f, h * 0.55f)
                close()
            }
        drawPath(gem, Color(0xFF8B6BE8))
        drawPath(
            gem,
            plum,
            style = Stroke(width = stroke * 0.75f, join = StrokeJoin.Round),
        )
        drawCircle(Color.White.copy(alpha = 0.82f), w * 0.028f, Offset(w * 0.47f, h * 0.51f))
    }
}
