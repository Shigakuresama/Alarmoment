package app.bridgealarm

import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.*
import java.time.format.DateTimeFormatter

fun day(at: Long): String {
    val date = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
    return when (date) {
        LocalDate.now() -> tr("Today", "Hoy")
        LocalDate.now().plusDays(1) -> tr("Tomorrow", "Mañana")
        else -> date.format(DateTimeFormatter.ofPattern("EEE, MMM d"))
    }
}

fun State.label() =
    when (this) {
        State.ARMED -> tr("Scheduled", "Programada")
        State.ERROR -> tr("Permission or scheduling error", "Error de permiso o programación")
        State.QUEUED -> tr("Waiting for a local slot", "En espera de espacio")
        State.DETECTED -> tr("Detected", "Detectada")
        State.SKIP -> tr("Excluded", "Excluida")
        State.MISSED -> tr("Time passed", "Hora pasada")
        State.DONE -> tr("Solved", "Superada")
        State.CANCELLED -> tr("Cancelled", "Cancelada")
        State.PAUSED -> tr("Paused", "En pausa")
        State.RINGING -> tr("Ringing", "Sonando")
    }

fun LazyListScope.home(
    a: MainActivity,
    view: ViewData,
    wide: Boolean,
    device: DeviceStatus,
    edit: (Alarm?) -> Unit,
    calendar: () -> Unit,
    practice: () -> Unit,
    browse: (String) -> Unit,
    rehearse: (String) -> Unit,
) {
    val future = view.alarms.comingUp()
    val next = future.firstOrNull()
    val names = view.choices.associate { it.id to it.name }
    val nextSource = names[next?.source]
    val hidden =
        view.alarms.filter {
            it.state == State.SKIP && it.custom && it.start > System.currentTimeMillis()
        }
    item {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.weight(1f)) { Heading("Bridge Alarm") }
            FilledTonalIconButton(onClick = { edit(null) }, modifier = Modifier.size(50.dp)) {
                Icon(Icons.Outlined.Add, tr("Add alarm", "Añadir alarma"))
            }
        }
    }
    item {
        if (wide)
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Box(Modifier.weight(1f)) { Hero(a, next, nextSource, edit, rehearse) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Requirements(a, device)
                    VolumeWarning(a, device)
                    SyncCard(a, view, device, calendar, browse)
                    Action(tr("Try a challenge", "Probar reto"), Icons.Outlined.Extension, practice)
                }
            }
        else Hero(a, next, nextSource, edit, rehearse)
    }
    if (!wide) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Requirements(a, device)
                VolumeWarning(a, device)
                SyncCard(a, view, device, calendar, browse)
            }
        }
    }
    if (future.isNotEmpty() || view.sources.isNotEmpty()) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Section(tr("Coming up", "Próximas")) }
                if (future.isNotEmpty())
                    Text(future.size.toString(), style = type.titleMedium, color = colors.primary)
            }
        }
        if (future.isEmpty())
            item {
                Panel {
                    Hint(
                        tr(
                            "No upcoming alarms. Check the events on this phone or review your calendar rules.",
                            "Sin alarmas próximas. Revisa los eventos del teléfono o las reglas de tus calendarios.",
                        ),
                    )
                    TextButton(onClick = calendar) {
                        Text(tr("Review calendars", "Revisar calendarios"))
                    }
                }
            }
        items(future, key = { it.id }) { AlarmRow(a, it, names[it.source], edit, rehearse) }
    }
    if (hidden.isNotEmpty()) {
        item { Section(tr("Excluded events", "Eventos excluidos")) }
        items(hidden, key = { it.id }) { AlarmRow(a, it, names[it.source], edit) }
    }
    val paused = view.alarms.filter { it.state == State.PAUSED }
    if (paused.isNotEmpty()) {
        item { Section(tr("Paused", "En pausa")) }
        items(paused, key = { it.id }) { AlarmRow(a, it, names[it.source], edit) }
    }
    if (next == null && !wide)
        item {
            Panel {
                Info(
                    Icons.Outlined.WbSunny,
                    tr("Try before bedtime", "Prueba antes de dormir"),
                    tr(
                        "Preview the sound and solve a challenge.",
                        "Prueba el sonido y resuelve un reto.",
                    ),
                    true,
                )
                OutlinedButton(practice, Modifier.fillMaxWidth()) {
                    Text(tr("Explore challenges", "Explorar retos"))
                }
            }
        }
    val history =
        view.alarms.filter { it.state in listOf(State.MISSED, State.DONE) }.takeLast(5).reversed()
    if (history.isNotEmpty())
        item {
            Section(tr("Recent", "Recientes"))
            Spacer(Modifier.height(12.dp))
            Panel {
                history.forEach {
                    Hint(a.time(it.fire) + " · " + it.title + " · " + it.state.label())
                }
            }
        }
}

@Composable
private fun Hero(
    a: MainActivity,
    next: Alarm?,
    source: String?,
    edit: (Alarm?) -> Unit,
    rehearse: (String) -> Unit,
) {
    var expand by rememberSaveable(next?.id) { mutableStateOf(false) }
    Column(
        Modifier.clip(Shell)
            .background(Ink)
            .clickable { if (next == null) edit(null) else expand = !expand }
            .semantics {
                if (next != null)
                    stateDescription =
                        if (expand) tr("Expanded", "Abierta") else tr("Collapsed", "Cerrada")
            },
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 23.dp, end = 20.dp, top = 22.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.Alarm, null, tint = Mint, modifier = Modifier.size(19.dp))
                Text(
                    if (next != null && next.state == State.ARMED)
                        tr("NEXT ALARM", "PRÓXIMA ALARMA") +
                            "   ·   " +
                            remainingText(next.fire, a.wallTime)
                    else tr("NEXT ALARM", "PRÓXIMA ALARMA"),
                    Modifier.weight(1f),
                    color = Mint,
                    style = type.labelLarge,
                    letterSpacing = 0.6.sp,
                )
                Icon(
                    if (next == null) Icons.Outlined.Add
                    else if (expand) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    tr("Alarm options", "Opciones"),
                    tint = Mint,
                )
            }
            Spacer(Modifier.height(10.dp))
            if (next == null) {
                Text(
                    tr("No alarms yet", "Sin alarmas"),
                    style = type.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(tr("Tap to create one", "Toca para crear una"), color = Mint)
            } else {
                val t = a.time(next.fire)
                AlarmTime(
                    t,
                    if (t.length > 6) 49 else 60,
                    align = androidx.compose.ui.text.style.TextAlign.Start,
                    color = Color.White,
                )
                Text(
                    day(next.fire) + "  ·  " + next.title,
                    style = type.titleMedium,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    next.statusText() +
                        next.startSuffix() +
                        "  ·  " +
                        next.challenge().label() +
                        source?.let { "  ·  " + it }.orEmpty(),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = if (next.state == State.ARMED) Mint else Peach,
                    style = type.labelLarge,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        Landscape(Modifier.fillMaxWidth())
        AnimatedVisibility(expand && next != null) {
            if (next != null)
                Panel {
                    Text(next.title, style = type.titleMedium)
                    if (!next.manual && next.lead > 0 && next.snoozes == 0)
                        Hint(next.leadSummary(a))
                    Options(a, next, edit, rehearse)
                }
        }
    }
}

@Composable
private fun SyncCard(
    a: MainActivity,
    v: ViewData,
    device: DeviceStatus,
    calendar: () -> Unit,
    browse: (String) -> Unit,
) {
    val connected = v.sources.isNotEmpty()
    val name = v.choices.firstOrNull { c -> v.sources.any { it.id == c.id } }?.name
    val showButton = !connected && device.calendar
    val single = v.sources.singleOrNull()
    val selected = v.choices.find { it.id == single?.id }
    Panel(if (showButton) Modifier else Modifier.clickable(onClick = calendar)) {
        Info(
            if (v.error.isEmpty()) Icons.Outlined.DateRange else Icons.Outlined.WarningAmber,
            if (v.sources.size > 1)
                v.sources.size.toString() + tr(" calendars connected", " calendarios conectados")
            else name ?: "Google Calendar",
            v.error.ifEmpty {
                if (!connected)
                    tr(
                        "Connect a calendar for AI-integration",
                        "Conecta un calendario para integrar la IA",
                    )
                else if (v.automaticSync == false)
                    tr(
                        "Phone auto-sync is off. Review sync.",
                        "Sincronización automática desactivada. Revisar.",
                    )
                else if (v.checked == 0L) tr("Waiting for events", "Esperando eventos")
                else tr("Phone checked at ", "Revisión local a las ") + a.time(v.checked)
            },
            v.error.isNotEmpty(),
        ) {
            if (connected && device.calendar) RefreshButton(a)
            else if (!showButton) Icon(Icons.Outlined.ChevronRight, null)
        }
        if (device.background.warnOnHome(connected)) BatteryLink(a, device.background)
        if (connected && device.calendar && selected != null && single != null) {
            OutlinedButton({ browse(single.id) }, Modifier.fillMaxWidth()) {
                Text(
                    tr("View events", "Ver eventos") +
                        " · " +
                        (v.reports[single.id]?.upcoming?.size?.toString() ?: "—"),
                )
            }
        }
        if (v.sources.size > 1 && device.calendar) {
            var list by rememberSaveable { mutableStateOf(false) }
            val links =
                v.choices.filter { calendarChoice -> v.sources.any { it.id == calendarChoice.id } }
            val complete = links.size == v.sources.size && links.all { it.id in v.reports }
            val count = if (complete) " · " + v.reports.values.sumOf { it.upcoming.size } else ""
            OutlinedButton({ list = !list }, Modifier.fillMaxWidth()) {
                Text(tr("View events", "Ver eventos") + count)
                Spacer(Modifier.width(6.dp))
                Icon(if (list) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
            }
            AnimatedVisibility(list) {
                Column {
                    for (link in links) {
                        TextButton({ browse(link.id) }, Modifier.fillMaxWidth()) {
                            Column(Modifier.weight(1f)) {
                                Text(link.name, style = type.titleSmall)
                                if (links.count { it.name == link.name } > 1) Hint(link.account)
                                Hint(v.calendarCount(link.id))
                            }
                            Icon(Icons.Outlined.ChevronRight, tr("Open", "Abrir"))
                        }
                    }
                    if (links.size != v.sources.size)
                        TextButton(calendar) {
                            Text(
                                tr(
                                    "Review unavailable calendars",
                                    "Revisar calendarios no disponibles",
                                ),
                            )
                        }
                }
            }
        }
        if (showButton) Action(tr("Choose a calendar", "Elegir calendario"), action = calendar)
    }
}

@Composable
private fun RefreshButton(a: MainActivity) {
    val engine = a.engine()
    val checking by engine.checking.collectAsStateWithLifecycle()
    var requested by remember { mutableStateOf(false) }
    val message =
        tr(
            "Phone checked. Google Calendar may still be syncing.",
            "Teléfono revisado. Google Calendar puede seguir sincronizando.",
        )
    val label = tr("Check for changes", "Buscar cambios")
    val tick = engine.inspections.collectAsStateWithLifecycle()
    LaunchedEffect(tick.value) {
        if (requested) {
            requested = false
            val error = engine.data.value.error
            android.widget.Toast.makeText(
                    a,
                    error.ifEmpty { message },
                    android.widget.Toast.LENGTH_SHORT,
                )
                .show()
        }
    }
    FilledTonalIconButton(
        onClick = {
            requested = true
            engine.inspect()
        },
        enabled = !checking,
        modifier = Modifier.size(48.dp),
    ) {
        if (checking) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        else Icon(Icons.Outlined.Refresh, label)
    }
}

fun Alarm.leadSummary(a: android.content.Context): String {
    val event = tr("Event at ", "Evento a las ") + a.time(start)
    return when {
        atStartInsteadOfLead ->
            tr(
                "At start · The $lead min reminder had passed",
                "Al empezar · Pasó el aviso de $lead min",
            )
        lead > 0 -> event + tr("  ·  $lead min early", "  ·  $lead min antes")
        else -> event
    }
}

@Composable
private fun AlarmRow(
    a: MainActivity,
    alarm: Alarm,
    source: String?,
    edit: (Alarm?) -> Unit,
    rehearse: ((String) -> Unit)? = null,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Panel(Modifier.clickable { open = !open }) {
        Info(
            if (alarm.manual) Icons.Outlined.Alarm else Icons.Outlined.DateRange,
            a.time(alarm.fire) + " · " + alarm.title,
            (if (alarm.state == State.PAUSED) alarm.pattern().label() else day(alarm.fire)) +
                " · " +
                alarm.challenge().label() +
                " · " +
                alarm.statusText() +
                source?.let { "  ·  " + it }.orEmpty(),
            alarm.manual,
        ) {
            Icon(
                if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                tr("Options", "Opciones"),
            )
        }
        if (alarm.manual && alarm.canUndoSkip(a.wallTime))
            Hint(tr("Next occurrence skipped", "Omitida la próxima repetición"))
        if (!alarm.manual && alarm.active && alarm.lead > 0 && alarm.snoozes == 0) {
            Text(alarm.leadSummary(a), color = colors.primary, style = type.labelLarge)
        }
        AnimatedVisibility(open) { Options(a, alarm, edit, rehearse) }
    }
}

@Composable
private fun Options(
    a: MainActivity,
    alarm: Alarm,
    edit: (Alarm?) -> Unit,
    rehearse: ((String) -> Unit)?,
) {
    val e = a.engine()
    val access by e.access.collectAsStateWithLifecycle()
    var task by remember(alarm) { mutableStateOf(alarm.task) }
    var lead by remember(alarm) { mutableIntStateOf(alarm.lead) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalDivider()
        if (!alarm.manual && alarm.armed >= alarm.detected && alarm.state == State.ARMED) {
            Hint(tr("Detected on phone · ", "Detectada en el teléfono · ") + a.time(alarm.detected))
        }
        if (rehearse != null && alarm.active) {
            if (alarm.challenge() == Task.PHRASE) {
                val view by e.data.collectAsStateWithLifecycle()
                val smart =
                    view.sources.any {
                        it.id == alarm.source && it.phraseStyle == PhraseStyle.SMART
                    }
                if (smart) {
                    Surface(color = colors.secondaryContainer, shape = Shell) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(16.dp))
                                Text(
                                    tr("Smart text", "Texto inteligente"),
                                    style = type.labelMedium,
                                )
                            }
                            Text(
                                alarm.phrase,
                                style = type.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                } else
                    Text(alarm.phrase, style = type.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton({ rehearse(alarm.id) }, Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Extension, null)
                Spacer(Modifier.width(8.dp))
                Text(tr("Practice saved challenge", "Practicar reto guardado"))
            }
        }
        if (alarm.manual) {
            Hint(
                if (alarm.pattern() == Pattern.CUSTOM)
                    DayOfWeek.entries
                        .filter { alarm.days and it.bit() != 0 }
                        .joinToString(" · ") { it.shortName() }
                else alarm.pattern().label(),
            )
            OutlinedButton(
                { e.enabled(alarm.id, alarm.state == State.PAUSED) },
                Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (alarm.state == State.PAUSED) tr("Resume alarm", "Reactivar alarma")
                    else tr("Pause alarm", "Pausar alarma"),
                )
            }
            if (alarm.daily && alarm.active && alarm.snoozes == 0) {
                val undo = alarm.canUndoSkip(a.wallTime)
                OutlinedButton({ e.skipNext(alarm.id) }, Modifier.fillMaxWidth()) {
                    Icon(if (undo) Icons.Outlined.Restore else Icons.Outlined.SkipNext, null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (undo) tr("Undo skip", "Deshacer omisión")
                        else tr("Skip next alarm", "Omitir la próxima alarma"),
                    )
                }
            }
            OutlinedButton({ edit(alarm) }, Modifier.fillMaxWidth()) {
                Text(tr("Edit alarm", "Editar alarma"))
            }
        } else {
            if (!alarm.active || alarm.lead == 0 || alarm.snoozes > 0) Hint(alarm.leadSummary(a))
            if (Policy.allows(access, Feature.EVENT_RULE)) {
                Text(tr("Challenge for this event", "Reto de esta cita"), style = type.labelLarge)
                Choices(availableTasks(access), task, { it.label() }) { task = it }
                Text(tr("Minutes before", "Minutos antes"), style = type.labelLarge)
                Choices(listOf(0, 5, 10, 15, 30, 60), lead, { "$it min" }) { lead = it }
                Action(tr("Apply to this event", "Aplicar al evento")) {
                    e.modify(alarm.id, false, lead, task)
                }
            }
        }
        TextButton({ e.modify(alarm.id, alarm.state != State.SKIP) }, Modifier.fillMaxWidth()) {
            Text(
                if (alarm.manual) tr("Delete alarm", "Eliminar alarma")
                else if (alarm.state == State.SKIP) tr("Enable alarm", "Activar alarma")
                else tr("Exclude this event", "Excluir este evento"),
            )
        }
    }
}

@Composable
fun ManualDialog(a: MainActivity, alarm: Alarm?, close: () -> Unit) {
    val access by a.engine().access.collectAsStateWithLifecycle()
    var title by rememberSaveable { mutableStateOf(alarm?.title.orEmpty()) }
    var clock by rememberSaveable { mutableStateOf(alarm?.clock ?: "07:00") }
    var repeat by rememberSaveable { mutableStateOf(alarm?.pattern() ?: Pattern.ONCE) }
    var custom by rememberSaveable { mutableIntStateOf(alarm?.days ?: 0) }
    val days = if (repeat == Pattern.CUSTOM) custom else repeat.days
    var task by rememberSaveable { mutableStateOf(alarm?.task ?: a.engine().defaultTask) }
    var sound by rememberSaveable { mutableStateOf(alarm?.sound.orEmpty()) }
    AlertDialog(
        modifier = Modifier.safeDrawingPadding().imePadding(),
        properties = androidx.compose.ui.window.DialogProperties(decorFitsSystemWindows = false),
        onDismissRequest = close,
        title = { Text(tr("Manual alarm", "Alarma manual")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Action(
                    a.time(nextDayTime(clock, System.currentTimeMillis())),
                    Icons.Outlined.Schedule,
                ) {
                    val t = LocalTime.parse(clock)
                    TimePickerDialog(
                            a,
                            { _, h, m -> clock = LocalTime.of(h, m).toString() },
                            t.hour,
                            t.minute,
                            DateFormat.is24HourFormat(a),
                        )
                        .show()
                }
                OutlinedTextField(
                    title,
                    { title = it.take(70) },
                    Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(tr("Label", "Nombre")) },
                )
                Text(tr("Repeat", "Repetir"), fontWeight = FontWeight.Medium)
                Choices(Pattern.entries, repeat, { it.label() }) { repeat = it }
                AnimatedVisibility(repeat == Pattern.CUSTOM) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DayOfWeek.entries.forEach { day ->
                            OptionChip(
                                custom and day.bit() != 0,
                                day.shortName(),
                                Modifier.widthIn(min = 83.dp),
                            ) {
                                custom = custom xor day.bit()
                            }
                        }
                    }
                }
                SoundChoice(a, sound) { sound = it }
                Text(tr("Challenge", "Reto"), fontWeight = FontWeight.Medium)
                Choices(availableTasks(access), task, { it.label() }) { task = it }
            }
        },
        confirmButton = {
            Button(
                {
                    a.engine().manual(title, clock, days, task, alarm?.id, sound)
                    close()
                },
                enabled = repeat != Pattern.CUSTOM || days != 0,
            ) {
                Text(
                    if (alarm?.state == State.PAUSED) tr("Save & enable", "Guardar y activar")
                    else tr("Save", "Guardar"),
                )
            }
        },
        dismissButton = { TextButton(close) { Text(tr("Cancel", "Cancelar")) } },
    )
}
