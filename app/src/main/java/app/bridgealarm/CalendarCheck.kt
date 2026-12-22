package app.bridgealarm

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// A request made to a voice assistant is never evidence of a saved Android alarm.
// Match the chosen occurrence, including its current start, on this phone.
internal data class EventCheck(
    val row: Alarm?,
    val matches: Boolean,
    val confirmed: Long?,
    val canInclude: Boolean,
)

internal fun checkEvent(
    source: Source,
    event: Occurrence,
    alarms: List<Alarm>,
    exact: Boolean,
    now: Long,
): EventCheck {
    val row = alarms.singleOrNull {
        it.source == source.id && it.eventKey() == event.eventKey() && it.start == event.start
    }
    val matches = if (row?.custom == true) row.active else source.acceptsTitle(event.title)
    val confirmed =
        row?.takeIf {
                exact &&
                    matches &&
                    it.state == State.ARMED &&
                    it.missingSince == 0L &&
                    it.fire > now
            }
            ?.fire
    val canInclude =
        event.start > now &&
            (row == null || row.state in setOf(State.CANCELLED, State.SKIP, State.MISSED))
    return EventCheck(row, matches, confirmed, canInclude)
}

@Composable
internal fun CalendarCheck(a: MainActivity, view: ViewData, exact: Boolean) {
    val linked = view.sources.associateBy { it.id }
    val choices = view.choices.filter { it.sync && it.id in linked }
    var open by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    // Don't silently fall back to a different source if sync is turned off on one of two calendars.
    val id = selected ?: view.sources.singleOrNull()?.id
    val calendar = choices.find { it.id == id }
    Panel {
        TextButton(
            { open = !open },
            Modifier.fillMaxWidth().semantics {
                stateDescription =
                    if (open) tr("Expanded", "Abierto") else tr("Collapsed", "Cerrado")
            },
        ) {
            Icon(Icons.Outlined.MicNone, null)
            Spacer(Modifier.width(8.dp))
            Text(tr("Test a Gemini request", "Probar con Gemini"), Modifier.weight(1f))
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
        }
        AnimatedVisibility(open) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (view.sources.size > 1) {
                    Hint(
                        tr(
                            "Choose the calendar you want Gemini to use.",
                            "Elige el calendario que quieres usar con Gemini.",
                        ),
                    )
                    choices.forEach { choice ->
                        FilterChip(
                            choice.id == selected,
                            { selected = choice.id },
                            label = {
                                Column(Modifier.padding(vertical = 6.dp)) {
                                    Text(view.labelFor(choice).title)
                                    Text(choice.account, style = type.bodySmall)
                                }
                            },
                        )
                    }
                }
                if (calendar == null) {
                    if (choices.isEmpty() || id != null) {
                        Hint(
                            tr(
                                "Waiting for this calendar to sync.",
                                "Esperando la sincronización de este calendario.",
                            ),
                        )
                        CheckCalendars(a)
                    }
                } else {
                    val example = voiceExample(choices, view.sources, calendar.id)
                    Text(example.example, style = type.bodyLarge, fontWeight = FontWeight.Medium)
                    Hint(example.note)
                    CheckCalendars(a)
                    key(calendar.id) {
                        EventPicker(a, linked.getValue(calendar.id), view, exact)
                    }
                }
            }
        }
    }
}

@Composable
private fun EventPicker(a: MainActivity, source: Source, view: ViewData, exact: Boolean) {
    val report = view.reports[source.id]
    val events = report?.upcoming.orEmpty().filter { it.start > a.wallTime }
    var picker by remember { mutableStateOf(false) }
    var eventId by rememberSaveable { mutableStateOf<String?>(null) }
    var slot by rememberSaveable { mutableLongStateOf(0L) }
    val event = events.singleOrNull { it.event == eventId && it.slot == slot }
    if (report == null || report.seriesUnavailable || report.reduced)
        Hint(
            tr(
                "Some events may be missing. Check sync before continuing.",
                "Pueden faltar citas. Revisa la sincronización antes de continuar.",
            ),
        )
    if (events.isNotEmpty()) {
        OutlinedButton({ picker = true }, Modifier.fillMaxWidth()) {
            Text(
                if (event == null) tr("Choose the test event", "Elegir la cita de prueba")
                else tr("Check another event", "Comprobar otra cita"),
            )
        }
    }
    if (picker)
        AlertDialog(
            onDismissRequest = { picker = false },
            title = { Text(tr("Choose an event", "Elige una cita")) },
            text = {
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(events) { item ->
                        TextButton(
                            {
                                eventId = item.event
                                slot = item.slot
                                picker = false
                            },
                            Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(item.title)
                                Hint(day(item.start) + " · " + a.time(item.start))
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ picker = false }) { Text(tr("Cancel", "Cancelar")) } },
        )
    if (event == null) {
        if (eventId != null || events.isEmpty())
            CheckLine(
                tr(
                    "Event not found on this phone. Check the calendar in Gemini’s reply, then retry.",
                    "La cita no aparece en el teléfono. Revisa el calendario en la respuesta de Gemini y vuelve a intentarlo.",
                ),
                false,
            )
        return
    }
    val check = checkEvent(source, event, view.alarms, exact, a.wallTime)
    val row = check.row
    Column(
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CheckLine(
            tr("Event found", "Cita encontrada") +
                " · " +
                event.title +
                " · " +
                day(event.start) +
                " " +
                a.time(event.start),
            true,
        )
        CheckLine(
            if (row?.custom == true && row.state == State.SKIP)
                tr("Excluded by you", "Excluida por ti")
            else ruleResult(source, event, row),
            check.matches,
        )
        val result =
            when {
                !exact -> tr("Exact alarm access is off", "Falta el permiso de alarmas exactas")
                check.confirmed != null ->
                    tr("Scheduled on this phone", "Programada en este teléfono") +
                        " · " +
                        day(check.confirmed) +
                        " " +
                        a.time(check.confirmed)
                row?.state == State.ARMED ->
                    tr("Waiting for confirmation", "Esperando confirmación")
                row != null && !check.canInclude -> row.statusText(a.engine().options.hourlyWindow())
                else -> tr("No alarm scheduled", "Sin alarma programada")
            }
        CheckLine(result, check.confirmed != null)
    }
    if (!exact && android.os.Build.VERSION.SDK_INT >= 31)
        Action(tr("Allow exact alarms", "Permitir alarmas exactas")) {
            a.settings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
        }
    else if (check.canInclude) {
        val at =
            a.time(
                CalendarTiming.alertAt(event.start, source.leadSeconds, System.currentTimeMillis()),
            )
        Action(tr("Set just this alarm for $at", "Activar solo esta alarma a las $at")) {
            a.engine().include(source.id, event)
        }
    } else if (check.confirmed != null && row?.atStartInsteadOfLead == true)
        Hint(row.leadSummary(a))
}
