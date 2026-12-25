package app.bridgealarm

import android.animation.ValueAnimator
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private fun Float.displayNumber() = toString().removeSuffix(".0").replace(".", tr(".", ","))

internal fun BubbleRule.speedLabel() = (speedPercent / 100f).displayNumber() + "×"

/** What someone made fainter, slower or faster, by the names the editor uses. */
internal fun BubbleRule.changedLook(): String? =
    listOfNotNull(
            (tr("Text opacity ", "Opacidad del texto ") + "$shownTextOpacity%")
                .takeIf { shownTextOpacity != 100 },
            (tr("Speed ", "Velocidad ") + speedLabel()).takeIf { speedPercent != 100 },
        )
        .joinToString(" · ")
        .ifEmpty { null }

@Composable
internal fun BubbleControls(
    draft: BubbleRule,
    background: (Int) -> Unit,
    letters: (Int) -> Unit,
    speed: (Int) -> Unit,
    direction: (BubbleDirection) -> Unit,
    lighting: (BubbleLight) -> Unit,
    interval: (Int) -> Unit,
) {
    val text = tr("Text opacity", "Opacidad del texto")
    val motion = tr("Animation speed", "Velocidad de animación")
    Panel {
        WholeWords(tr("Opacity", "Opacidad"), style = type.titleLarge)
        BubbleSlider(
            tr("Background opacity", "Opacidad del fondo"),
            tr("Bubble opacity", "Opacidad de la burbuja"),
            draft.opacity,
            if (draft.light.surface) 25..70 else 25..100,
            5,
            "${draft.opacity}%",
            background,
        )
        BubbleSlider(
            text,
            text,
            draft.shownTextOpacity,
            if (draft.light.letters) 25..70 else BubbleRule.editableTextOpacity,
            5,
            "${draft.shownTextOpacity}%",
            letters,
        )
        WholeWords(tr("Light up", "Iluminar"), style = type.titleMedium)
        ChoiceRows(BubbleLight.entries, draft.light, lighting, preferredColumns = 2) { item, _ ->
            ChoiceText(item.label())
        }
        if (draft.light != BubbleLight.OFF) {
            val every = tr("Interval", "Intervalo")
            val ms = draft.intervalMs
            BubbleSlider(
                every,
                every,
                ms,
                BubbleRule.intervalRange,
                100,
                if (ms < 1000) "$ms ms" else (ms / 1000f).displayNumber() + " s",
                interval,
            )
        }
        if (BubbleAccess.supported && (draft.opacity > 80 || draft.shownTextOpacity > 80)) {
            Hint(
                tr(
                    "Over other apps the bubble stays at or below 80% opacity so taps pass through.",
                    "Sobre otras apps, la opacidad total se limita al 80 % para dejar pasar los toques.",
                ),
            )
        }
    }
    Panel {
        WholeWords(tr("Movement", "Movimiento"), style = type.titleLarge)
        val seconds = ((draft.travelMillis / 100f).roundToInt() / 10f).displayNumber()
        BubbleSlider(
            motion,
            motion,
            draft.speedPercent,
            BubbleRule.speedRange,
            25,
            draft.speedLabel() + "  ·  " + seconds + " s",
            speed,
        )
        Hint(
            when {
                !ValueAnimator.areAnimatorsEnabled() ->
                    tr(
                        "Android animations are off. Speed sets how long the bubble stays on screen.",
                        "Las animaciones están desactivadas en Android. La velocidad define cuánto dura la burbuja.",
                    )
                draft.direction == BubbleDirection.STILL ->
                    tr(
                        "Adjust how long the bubble stays and how fast its effects play.",
                        "Ajusta cuánto dura la burbuja y la velocidad de sus efectos.",
                    )
                else ->
                    tr(
                        "Tap Test to see it move. Speed doesn’t change how often it appears.",
                        "Pulsa Probar para ver la velocidad. El horario de los avisos se mantiene.",
                    )
            },
        )
        Text(tr("Direction", "Dirección"), style = type.titleMedium)
        DirectionPad(draft.direction, direction)
    }
}

@Composable
private fun BubbleSlider(
    label: String,
    description: String,
    value: Int,
    range: IntRange,
    step: Int,
    display: String,
    update: (Int) -> Unit,
) {
    val focus = LocalFocusManager.current
    Column {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            WholeWords(label, Modifier.weight(1f), style = type.titleMedium)
            Text(
                display,
                color = colors.primary,
                style = type.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        Slider(
            value.toFloat(),
            {
                focus.clearFocus()
                update(it.roundToInt())
            },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (range.last - range.first) / step - 1,
            modifier =
                Modifier.semantics {
                    contentDescription = description
                    stateDescription = display
                },
        )
    }
}

@Composable
internal fun ShapePicker(rule: BubbleRule, pick: (BubbleShape) -> Unit) {
    Text(tr("Shape", "Forma") + " · " + rule.shape.label(), style = type.titleMedium)
    FlowRow(
        Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        maxItemsInEachRow = 4,
    ) {
        BubbleShape.entries.forEach { shape ->
            val selected = shape == rule.shape
            val name = shape.label()
            val tile = RoundedCornerShape(16.dp)
            Box(
                Modifier.weight(1f)
                    .sizeIn(minWidth = 48.dp, minHeight = 58.dp)
                    .clip(tile)
                    .background(
                        if (selected) colors.secondaryContainer else colors.surfaceContainer,
                    )
                    .then(if (selected) Modifier.border(1.5.dp, colors.primary, tile) else Modifier)
                    .selectable(selected, role = Role.RadioButton) { pick(shape) }
                    .semantics { contentDescription = name },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(44.dp, 31.dp)
                        .background(rule.color.tint(), BubbleOutline(shape, 7f)),
                )
            }
        }
    }
}

@Composable
internal fun DirectionPad(current: BubbleDirection, pick: (BubbleDirection) -> Unit) {
    val mix = BubbleDirection.MIX
    val tile = RoundedCornerShape(16.dp)
    val colorsPrimary = colors.primary
    val colorsBase = colors.surfaceContainer
    fun Modifier.cell(item: BubbleDirection): Modifier {
        val active = item == current
        return clip(tile).background(if (active) colorsPrimary else colorsBase).selectable(
            active,
            role = Role.RadioButton,
        ) {
            pick(item)
        }
    }
    FlowRow(
        Modifier.fillMaxWidth().selectableGroup(),
        verticalArrangement = Arrangement.Center,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (y in -1..1) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (x in -1..1) {
                    val item =
                        BubbleDirection.entries.single { it != mix && it.x == x && it.y == y }
                    val name = item.label()
                    Box(
                        Modifier.size(50.dp).cell(item).semantics {
                            text = AnnotatedString(name)
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        val ink = if (item == current) colors.onPrimary else colors.onSurface
                        Canvas(Modifier.size(26.dp)) {
                            if (item == BubbleDirection.STILL) drawCircle(ink, 5.dp.toPx())
                            else
                                rotate(
                                    kotlin.math.atan2(y.toFloat(), x.toFloat()) * 180f /
                                        kotlin.math.PI.toFloat(),
                                ) {
                                    val tip = center + Offset(9.dp.toPx(), 0f)
                                    val stroke = 2.5.dp.toPx()
                                    drawLine(
                                        ink,
                                        center - Offset(9.dp.toPx(), 0f),
                                        tip,
                                        stroke,
                                        StrokeCap.Round,
                                    )
                                    for (sign in listOf(-1, 1)) {
                                        drawLine(
                                            ink,
                                            tip,
                                            center + Offset(2.dp.toPx(), sign * 7.dp.toPx()),
                                            stroke,
                                            StrokeCap.Round,
                                        )
                                    }
                                }
                        }
                    }
                }
            }
        }
        Box(
            Modifier.weight(1f)
                .widthIn(min = 100.dp)
                .heightIn(min = 50.dp)
                .align(Alignment.CenterVertically)
                .cell(mix)
                .padding(8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(mix.label(), color = if (current == mix) colors.onPrimary else colors.onSurface)
        }
    }
}
