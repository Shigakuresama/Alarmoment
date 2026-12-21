package app.bridgealarm

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

/** Edit just one occurrence. The rest of the calendar keeps its own rule. */
@Composable
internal fun EventAlarmEditor(a: MainActivity, alarm: Alarm) {
    if (!alarm.canEditEvent(System.currentTimeMillis())) return
    var result by remember(alarm.id) { mutableStateOf<Boolean?>(null) }
    var saving by remember(alarm.id) { mutableStateOf(false) }
    key(alarm.id, alarm.start, alarm.fire, alarm.task, alarm.leadSeconds) {
        var expanded by rememberSaveable { mutableStateOf(false) }
        var task by rememberSaveable { mutableStateOf(alarm.task) }
        var recurrence by rememberSaveable { mutableStateOf(alarm.repeatOptions()) }
        var early by rememberSaveable { mutableIntStateOf(alarm.leadSeconds) }
        OutlinedButton(
            {
                expanded = !expanded
                result = null
                if (!expanded) {
                    recurrence = alarm.repeatOptions()
                    task = alarm.task
                    early = alarm.leadSeconds
                }
            },
            Modifier.fillMaxWidth(),
            enabled = !saving,
        ) {
            Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                if (expanded) tr("Cancel changes", "Cancelar cambios")
                else tr("Edit this alarm", "Editar esta alarma"),
            )
        }
        AnimatedVisibility(expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Challenge for this event", "Reto de esta cita"), style = type.labelLarge)
                TaskPicker(task) { task = it }
                if (alarm.series.isEmpty()) RepeatEditor(a, recurrence, alarm) { recurrence = it }
                AdvancePicker(
                    early,
                    preview = { a.eventPreview(alarm.start, it) },
                ) {
                    early = it
                }
                val preview = recurrence.apply(alarm.copy(leadSeconds = early),
                    alarm.anchor.takeIf { it > 0 } ?: alarm.start, a.wallTime, a.engine().options.hourlyWindow())
                val planned = if (recurrence.daily || recurrence.hours > 0) preview.fire
                    else CalendarTiming.alertAt(alarm.start, early, a.wallTime)
                a.RefreshDraftAt(planned)
                val needsStop = alarm.repeats && !recurrence.daily && recurrence.hours == 0
                if (needsStop) Hint(tr("Use Stop repeating in alarm options.", "Usa Detener repetición en las opciones."))
                else if (!preview.active) Hint(tr("No rings before the end.", "No quedan alarmas antes del final."))
                else Hint(tr("Rings at ", "Sonará a las ") + a.stamp(planned))
                if (early > 0 && planned == alarm.start) {
                    Hint(
                        tr(
                            "The advance time has passed. This alarm will ring when the event starts.",
                            "Ya pasó el aviso previo. La alarma sonará al empezar el evento.",
                        ),
                    )
                }
                Button(
                    {
                        saving = true
                        a.engine().editEvent(alarm, early, task, recurrence) {
                            saving = false
                            result = it
                            if (it) expanded = false
                        }
                    },
                    Modifier.fillMaxWidth(),
                    enabled = !saving && preview.active && !needsStop,
                ) {
                    Text(tr("Apply to this event", "Aplicar al evento"))
                }
            }
        }
    }
    result?.let {
        Text(
            if (it) tr("Saved for this event only.", "Guardado solo para esta cita.")
            else
                tr(
                    "Couldn’t update this event. Check the latest schedule.",
                    "No se pudo actualizar la cita. Revisa el horario actual.",
                ),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = type.bodyMedium,
            color = if (it) colors.primary else colors.error,
        )
    }
}
