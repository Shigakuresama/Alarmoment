package app.bridgealarm

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

/** Opens [EventAlarmEditor] under the alarm's other actions. */
internal fun editEventAction(run: () -> Unit) =
    CardAction(
        Artwork.PENCIL,
        tr("Edit", "Editar"),
        tr("Edit this alarm", "Editar esta alarma"),
        run = run,
    )

/** Leaves one calendar event without an alarm, or gives it back. */
internal fun excludeAction(a: MainActivity, alarm: Alarm): CardAction {
    val skipped = alarm.state == State.SKIP
    return CardAction(
        if (skipped) Artwork.DONE else Artwork.EXCLUDE,
        if (skipped) tr("Enable", "Activar") else tr("Exclude", "Excluir"),
        if (skipped) tr("Enable alarm", "Activar alarma")
        else tr("Exclude this event", "Excluir este evento"),
    ) {
        a.engine().modify(alarm.id, !skipped)
    }
}

/** Whether the editor is open. Any change to the alarm itself closes it. */
@Composable
internal fun rememberEventEditing(alarm: Alarm) =
    rememberSaveable(alarm.id, alarm.start, alarm.fire, alarm.task, alarm.leadSeconds) {
        mutableStateOf(false)
    }

/** Edit just one occurrence. The rest of the calendar keeps its own rule. */
@Composable
internal fun EventAlarmEditor(
    a: MainActivity,
    alarm: Alarm,
    expanded: Boolean,
    close: () -> Unit,
) {
    if (!alarm.canEditEvent(System.currentTimeMillis())) return
    var result by remember(alarm.id) { mutableStateOf<Boolean?>(null) }
    var saving by remember(alarm.id) { mutableStateOf(false) }
    LaunchedEffect(expanded) { if (expanded) result = null }
    AnimatedVisibility(expanded) {
        // Closing forgets the draft, so it always opens with the saved choices.
        key(alarm.id, alarm.start, alarm.fire, alarm.task, alarm.leadSeconds) {
            var task by rememberSaveable { mutableStateOf(alarm.task) }
            var recurrence by rememberSaveable { mutableStateOf(alarm.repeatOptions()) }
            var early by rememberSaveable { mutableIntStateOf(alarm.leadSeconds) }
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
                if (needsStop) Hint(tr("To stop it, use End repeat.", "Para detenerla, usa No repetir."))
                else if (!preview.active) Hint(tr("No rings before the end.", "No quedan alarmas antes del final."))
                else Hint(tr("Next ring: ", "Próximo aviso: ") + a.stamp(planned))
                if (early > 0 && planned == alarm.start) {
                    Hint(
                        tr(
                            "The advance time has passed. This alarm will ring when the event starts.",
                            "Ya pasó el aviso previo. La alarma sonará al empezar el evento.",
                        ),
                    )
                }
                MainButton(
                    {
                        saving = true
                        a.engine().editEvent(alarm, early, task, recurrence) {
                            saving = false
                            result = it
                            if (it) close()
                        }
                    },
                    Modifier.fillMaxWidth(),
                    enabled = !saving && preview.active && !needsStop,
                ) {
                    Text(tr("Apply to this event", "Aplicar al evento"))
                }
                PlainButton(close, Modifier.fillMaxWidth(), enabled = !saving) {
                    Text(tr("Cancel changes", "Cancelar cambios"))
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
