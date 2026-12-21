package app.bridgealarm

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

@Composable
internal fun AlarmVolume(a: MainActivity, options: WakeOptions, update: (WakeOptions) -> Unit) {
    val (current, max) = a.alarmLevel.level
    Panel {
        Info(
            Icons.AutoMirrored.Outlined.VolumeUp,
            tr("Gradual volume", "Volumen gradual"),
            if (current == 0) tr("Alarm volume is off", "Volumen de alarma apagado")
            else
                tr(
                    "Android alarm volume · $current of $max",
                    "Volumen de alarmas en Android · $current de $max",
                ),
            warm = current == 0,
        )
        Hint(tr("Time to reach full volume", "Tiempo hasta el volumen máximo"))
        ChoiceRows(
            AlarmRamp.durations,
            options.fadeSeconds,
            { update(options.copy(fadeSeconds = it)) },
            preferredColumns = 4,
        ) { seconds, _ ->
            ChoiceText(
                when {
                    seconds == 0 -> tr("Off", "No")
                    seconds >= 60 && seconds % 60 == 0 -> "${seconds / 60} min"
                    else -> "$seconds s"
                },
            )
        }
        AnimatedVisibility(options.fadeSeconds > 0) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Start at", "Empezar al"), style = type.titleSmall)
                ChoiceRows(
                    AlarmRamp.starts,
                    options.fadeStartPercent,
                    { update(options.copy(fadeStartPercent = it)) },
                    preferredColumns = 4,
                ) { percent, _ ->
                    ChoiceText("$percent%")
                }
                val ramp = AlarmRamp.from(options.fadeSeconds, options.fadeStartPercent)
                if (ramp != null) VolumeCurve(ramp, options.fadeSeconds, options.fadeStartPercent)
                Hint(
                    tr(
                        "Rises to the alarm volume set on this phone. Silent calls are fine. In Do Not Disturb, allow alarms.",
                        "Sube hasta el volumen de alarmas del teléfono. Puedes silenciar las llamadas. En No molestar, permite las alarmas.",
                    ),
                )
            }
        }
        OutlinedButton({ a.settings(Settings.ACTION_SOUND_SETTINGS) }, Modifier.fillMaxWidth()) {
            Text(tr("Adjust alarm volume", "Ajustar volumen de alarma"))
        }
    }
}

@Composable
private fun VolumeCurve(ramp: AlarmRamp, seconds: Int, start: Int) {
    val primary = colors.primary
    val track = colors.outlineVariant
    val progress = remember { Animatable(0f) }
    LaunchedEffect(seconds, start) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(950))
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(60.dp).padding(6.dp)) {
            val width = size.width
            val height = size.height
            fun point(f: Float) = Offset(f * width, height * (1f - ramp.gain(f)))
            val curve =
                Path().apply {
                    moveTo(0f, point(0f).y)
                    for (i in 1..48) {
                        val p = point(i / 48f)
                        lineTo(p.x, p.y)
                    }
                }
            drawLine(track, Offset(0f, height), Offset(width, height), 1.dp.toPx())
            drawPath(curve, primary, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
            curve.lineTo(width, height)
            curve.lineTo(0f, height)
            curve.close()
            drawPath(
                curve,
                Brush.verticalGradient(
                    listOf(primary.copy(alpha = .2f), primary.copy(alpha = .02f)),
                ),
            )
            drawCircle(primary, 4.dp.toPx(), point(progress.value))
        }
        Text(
            tr("$start% to 100% in $seconds s", "Del $start % al 100 % en $seconds s"),
            style = type.labelLarge,
            color = primary,
        )
    }
}
