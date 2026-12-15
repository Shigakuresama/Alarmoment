package app.bridgealarm

import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.ZoneId

private fun MainActivity.readableMinute(value: Int) =
    time(
        LocalDate.now()
            .atTime(value / 60, value % 60)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli(),
    )

@Composable
fun BubbleSettings(a: MainActivity) {
    val store = a.bubbles
    val rule by store.rule.collectAsStateWithLifecycle()
    var edit by rememberSaveable { mutableStateOf(false) }
    Panel {
        Info(
            Icons.Outlined.Forum,
            tr("Bubble reminder", "Recordatorio flotante"),
            if (rule.enabled)
                "${a.readableMinute(rule.from)} – ${a.readableMinute(rule.until)} · " +
                    tr("Up to ${rule.limit} a day", "Hasta ${rule.limit} al día")
            else
                tr(
                    "A gentle note while you use Bridge. Off by default.",
                    "Un aviso discreto al usar Bridge. Apagado inicialmente.",
                ),
            true,
        )
        if (rule.valid) {
            Text(rule.text, fontFamily = rule.font.family(), style = type.titleMedium)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                    rule.enabled,
                    role = Role.Switch,
                ) {
                    store.update(rule.copy(enabled = it))
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("Show reminders", "Mostrar recordatorios"), Modifier.weight(1f))
                Switch(rule.enabled, null)
            }
        }
        OutlinedButton({ edit = true }, Modifier.fillMaxWidth()) {
            Text(
                if (rule.valid) tr("Edit reminder", "Editar recordatorio")
                else tr("Create reminder", "Crear recordatorio"),
            )
        }
        if (rule.valid)
            TextButton({ store.preview.value = rule }) {
                Text(tr("Preview bubble", "Probar burbuja"))
            }
    }
    if (edit) BubbleEditor(a, rule) { edit = false }
}

@Composable
private fun BubbleEditor(a: MainActivity, rule: BubbleRule, close: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(rule.text) }
    var from by rememberSaveable { mutableIntStateOf(rule.from) }
    var until by rememberSaveable { mutableIntStateOf(rule.until) }
    var font by rememberSaveable { mutableStateOf(rule.font) }
    var opacity by rememberSaveable { mutableIntStateOf(rule.opacity) }
    var direction by rememberSaveable { mutableStateOf(rule.direction) }
    var limit by rememberSaveable { mutableIntStateOf(rule.limit) }
    val candidate = BubbleRule(text, from, until, font, opacity, direction, limit, true)
    fun clock(at: Int, set: (Int) -> Unit) {
        TimePickerDialog(
                a,
                { _, h, m -> set(h * 60 + m) },
                at / 60,
                at % 60,
                DateFormat.is24HourFormat(a),
            )
            .show()
    }
    FormSheet(
        tr("Bubble reminder", "Recordatorio flotante"),
        tr("Save and enable", "Guardar y activar"),
        candidate.valid,
        close,
        {
            a.bubbles.update(candidate)
            close()
        },
    ) {
        Hint(
            tr(
                "Only inside Bridge while the phone is unlocked. Hidden during alarms, calls, games and other apps.",
                "Solo dentro de Bridge con el teléfono desbloqueado. Se oculta durante alarmas, llamadas, juegos y otras apps.",
            ),
        )
        OutlinedTextField(
            text,
            { text = it.take(80) },
            Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(tr("Reminder phrase", "Frase de aviso")) },
        )
        Surface(color = Ink.copy(alpha = opacity / 100f), shape = RoundedCornerShape(24.dp)) {
            Text(
                text.ifBlank { tr("Take a stretch", "Estírate un poco") },
                Modifier.padding(16.dp),
                color = Color.White,
                style =
                    type.titleMedium.copy(
                        shadow = androidx.compose.ui.graphics.Shadow(Color.Black, blurRadius = 5f),
                    ),
                fontFamily = font.family(),
            )
        }
        Text(tr("Font", "Tipo de letra"), style = type.titleSmall)
        Choices(BubbleFont.entries, font, { it.label() }) { font = it }
        Text(tr("Opacity", "Opacidad") + " · $opacity%", style = type.titleSmall)
        Slider(
            opacity.toFloat(),
            { opacity = it.toInt() },
            valueRange = 25f..100f,
            steps = 14,
            modifier =
                Modifier.semantics {
                    contentDescription = tr("Bubble opacity", "Opacidad de la burbuja")
                },
        )
        Text(tr("Direction", "Dirección"), style = type.titleSmall)
        Choices(BubbleDirection.entries, direction, { it.label() }) { direction = it }
        Text(tr("Time window", "Horario"), style = type.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ clock(from) { from = it } }) {
                Text(tr("From ", "Desde ") + a.readableMinute(from))
            }
            OutlinedButton({ clock(until) { until = it } }) {
                Text(tr("Until ", "Hasta ") + a.readableMinute(until))
            }
        }
        if (until <= from)
            Hint(
                if (until == from) tr("All day", "Todo el día")
                else tr("Ends the next day", "Termina al día siguiente"),
            )
        Text(tr("Daily maximum", "Máximo diario"), style = type.titleSmall)
        Choices(listOf(1, 2, 3), limit, { it.toString() }) { limit = it }
        Hint(
            tr(
                "Random gaps of 30–60 minutes. Missed reminders are skipped. Choose Still to turn off motion.",
                "Intervalos aleatorios de 30 a 60 minutos. Se omiten avisos perdidos. Elige Fijo para quitar el movimiento.",
            ),
        )
    }
}
