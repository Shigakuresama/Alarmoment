package app.bridgealarm

import android.animation.ValueAnimator
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private fun Float.displayNumber() = toString().removeSuffix(".0").replace(".", tr(".", ","))

internal fun BubbleRule.speedLabel() = (speedPercent / 100f).displayNumber() + "×"

@Composable
internal fun BubbleControls(
    draft: BubbleRule,
    background: (Int) -> Unit,
    letters: (Int) -> Unit,
    speed: (Int) -> Unit,
    direction: (BubbleDirection) -> Unit,
) {
    val text = tr("Text opacity", "Opacidad del texto")
    val motion = tr("Animation speed", "Velocidad de animación")
    Panel {
        Text(tr("Opacity", "Opacidad"), style = type.titleLarge)
        BubbleSlider(
            tr("Background opacity", "Opacidad del fondo"),
            tr("Bubble opacity", "Opacidad de la burbuja"),
            draft.opacity,
            25..100,
            5,
            "${draft.opacity}%",
            background,
        )
        BubbleSlider(
            text,
            text,
            draft.textOpacity,
            BubbleRule.textOpacityRange,
            5,
            "${draft.textOpacity}%",
            letters,
        )
        if (
            BuildConfig.EXTERNAL_BUBBLES &&
                android.os.Build.VERSION.SDK_INT >= 30 &&
                (draft.opacity > 80 || draft.textOpacity > 80)
        ) {
            Hint(
                tr(
                    "Over other apps the bubble stays at or below 80% opacity so taps pass through.",
                    "Sobre otras apps, la opacidad total se limita al 80 % para dejar pasar los toques.",
                ),
            )
        }
    }
    Panel {
        Text(tr("Movement", "Movimiento"), style = type.titleLarge)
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
        Choices(BubbleDirection.entries, draft.direction, { it.label() }, direction)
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
            Text(label, Modifier.weight(1f), style = type.titleMedium)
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
