package app.bridgealarm

import android.content.ContentUris
import android.content.Intent
import android.provider.CalendarContract
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private fun MainActivity.googleCalendar() {
    val uri =
        ContentUris.withAppendedId(
            CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build(),
            System.currentTimeMillis(),
        )
    runCatching {
        startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage("com.google.android.calendar"))
    }
        .onFailure { settings(Settings.ACTION_SYNC_SETTINGS) }
}

@Composable
fun CheckCalendars(a: MainActivity) {
    val e = a.engine()
    val running by e.checking.collectAsStateWithLifecycle()
    val view by e.data.collectAsStateWithLifecycle()
    var attempted by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SoftButton(
            {
                attempted = true
                e.inspect()
            },
            enabled = !running,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Illustration(Artwork.SEARCH, Modifier.size(26.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                if (running) tr("Checking this phone…", "Revisando el teléfono…")
                else tr("Check for changes", "Buscar cambios"),
            )
        }
        if (attempted && !running && view.error.isEmpty())
            Text(
                tr(
                    "Phone checked. Google Calendar may still be syncing.",
                    "Teléfono revisado. Google Calendar puede seguir sincronizando.",
                ),
                style = type.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
    }
}

@Composable
fun CalendarLink(a: MainActivity) {
    PlainButton({ a.googleCalendar() }, Modifier.fillMaxWidth()) {
        Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(tr("Open Google Calendar", "Abrir Google Calendar"))
    }
}

fun ViewData.calendarCount(id: String): String {
    val count = alarms.count { it.source == id && it.state == State.ARMED }
    val report = reports[id]
    val total = report?.upcoming?.size
    val events =
        if (total == null) tr("Waiting for sync", "Esperando sincronización")
        else if (total == 1) tr("1 event on phone", "1 cita en el teléfono")
        else tr("$total events on phone", "$total citas en el teléfono")
    val alerts =
        if (count == 1) tr("1 scheduled", "1 programada")
        else tr("$count scheduled", "$count programadas")
    if (report?.seriesUnavailable == true || report?.reduced == true)
        return tr("Partial list", "Lista parcial") + " · " + alerts
    return "$events · $alerts"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventsSheet(
    a: MainActivity,
    v: ViewData,
    c: CalendarChoice,
    src: Source,
    background: BackgroundAccess,
    close: () -> Unit,
) {
    val report = v.reports[c.id]
    val status = remember(v, c, src) { CalendarStatus.from(v, c, src) }
    var showHelp by rememberSaveable(c.id) { mutableStateOf(false) }
    val index =
        remember(v.alarms, c.id) {
            v.alarms.filter { it.source == c.id }.associateBy { it.eventKey() }
        }
    var field by
        rememberSaveable(c.id, stateSaver = TextFieldValue.Saver) {
            mutableStateOf(TextFieldValue())
        }
    val query = field.text
    val keyboard = LocalSoftwareKeyboardController.current
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var unarmed by rememberSaveable(c.id) { mutableStateOf(false) }
    val visible =
        remember(report, index, query, unarmed) {
            report?.upcoming.orEmpty().filter { item ->
                item.title.contains(query.trim(), ignoreCase = true) &&
                    (!unarmed || index[item.eventKey()]?.state != State.ARMED)
            }
        }
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.background,
        dragHandle = null,
    ) {
        Column(Modifier.fillMaxWidth().imePadding()) {
            Row(
                Modifier.fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    val label = v.labelFor(c)
                    Text(label.title, style = type.titleLarge, fontWeight = FontWeight.Bold)
                    label.account?.let { Hint(it) }
                    Text(
                        v.calendarCount(c.id),
                        style = type.bodyMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                IconButton(close) { Icon(Icons.Outlined.Close, tr("Close", "Cerrar")) }
            }
            val state = rememberLazyListState()

            LazyColumn(
                Modifier.fillMaxWidth().weight(1f, fill = false),
                state = state,
                contentPadding =
                    PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "check") {
                    if (!typing || report?.upcoming.isNullOrEmpty())
                        Panel {
                            if (report == null) {
                                Text(
                                    tr(
                                        "Could not read this calendar. Saved alarms are unchanged.",
                                        "No se pudo leer este calendario. Se conservan las alarmas.",
                                    ),
                                )
                            } else {
                                val checked = a.time(report.checkedAt.wholeMinute())
                                Hint(
                                    tr("On this phone at $checked", "En el teléfono a ${las(checked)}") +
                                        "  ·  " +
                                        src.ruleLabel(),
                                )
                                if (src.allDayMinutes in 0..1439) Hint(src.allDayLabel(a))
                                if (report.allDay > 0 || report.declined > 0)
                                    Hint(
                                        tr(
                                            "Ignored · ${report.allDay} all-day · ${report.declined} declined",
                                            "Omitidos · ${report.allDay} de día completo · ${report.declined} rechazados",
                                        ),
                                    )
                                if (report.seriesUnavailable)
                                    Hint(
                                        tr(
                                            "The calendar didn’t return every repeat. Check the next dates before sharing.",
                                            "El calendario no devolvió todas las repeticiones. Revisa las próximas fechas antes de compartir.",
                                        ),
                                    )
                                if (report.reduced)
                                    Hint(
                                        tr(
                                            "Some calendar details are unavailable on this phone.",
                                            "Algunos datos no están disponibles en este teléfono.",
                                        ),
                                    )
                            }
                            if (index.values.any { it.active && it.missingSince > 0 }) {
                                Hint(
                                    tr(
                                        "Some events are missing from the phone. Their alarms stay on while we recheck.",
                                        "Faltan citas en el teléfono. Sus alarmas se conservan mientras se verifican.",
                                    ),
                                )
                            }
                            CheckCalendars(a)
                            if (!status.needsHelp) {
                                PlainButton({ showHelp = !showHelp }, Modifier.fillMaxWidth()) {
                                    Text(
                                        if (showHelp) tr("Hide help", "Ocultar ayuda")
                                        else tr("Missing an event?", "¿Falta alguna cita?"),
                                    )
                                }
                            }
                        }
                }
                if (status.needsHelp || showHelp)
                    item(key = "support") { CalendarHelp(a, status, background) }
                if (report != null && report.upcoming.isNotEmpty()) {
                    item(key = "search") {
                        OutlinedTextField(
                            field,
                            { if (it.text.length <= 120) field = it },
                            Modifier.fillMaxWidth(),
                            keyboardOptions =
                                KeyboardOptions(
                                    autoCorrectEnabled = false,
                                    imeAction = ImeAction.Search,
                                ),
                            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                            singleLine = true,
                            label = { Text(tr("Find an event", "Buscar un evento")) },
                            leadingIcon = { Illustration(Artwork.SEARCH, Modifier.size(28.dp)) },
                            trailingIcon =
                                if (query.isEmpty()) null
                                else {
                                    {
                                        IconButton({ field = TextFieldValue() }) {
                                            Icon(
                                                Icons.Outlined.Close,
                                                tr("Clear search", "Borrar búsqueda"),
                                            )
                                        }
                                    }
                                },
                        )
                        Choices(
                            listOf(false, true),
                            unarmed,
                            {
                                if (it) tr("Not scheduled", "Sin programar")
                                else tr("All events", "Todos")
                            },
                            Modifier.padding(top = 8.dp),
                        ) {
                            unarmed = it
                        }
                    }
                    if (visible.isEmpty())
                        item {
                            Hint(
                                if (query.isBlank())
                                    tr(
                                        "All listed events have alarms.",
                                        "Todos los eventos de la lista tienen alarma.",
                                    )
                                else
                                    tr(
                                        "No matches on this phone.",
                                        "No hay coincidencias en el teléfono.",
                                    ),
                            )
                        }
                    items(visible, key = { it.event + ":" + it.slot }) { event ->
                        EventStatus(a, src, event, index[event.eventKey()])
                    }
                }
                if (!status.needsHelp && !showHelp && visible.isEmpty()) {
                    item(key = "support") { CalendarHelp(a, status, background) }
                }
            }
        }
    }
}

@Composable
private fun EventStatus(a: MainActivity, source: Source, item: Occurrence, alarm: Alarm?) {
    val e = a.engine()
    val time = a.time(item.start)
    val scheduled = alarm?.state == State.ARMED
    val unscheduled =
        alarm == null || alarm.state in setOf(State.CANCELLED, State.SKIP, State.MISSED)
    val reason =
        when {
            scheduled ->
                a.time(alarm.fire).let { tr("Scheduled for $it", "Programada a ${las(it)}") } +
                    otherDay(alarm.fire, item.start) +
                    " · " +
                    alarm.challenge().label()
            alarm?.state == State.SKIP && alarm.custom -> tr("Excluded by you", "Excluido por ti")
            alarm?.state == State.MISSED && item.start > System.currentTimeMillis() ->
                tr("The advance alert time has passed.", "Ya pasó el aviso previo.")
            source.mode == Mode.PREFIX && !source.acceptsTitle(item.title) && unscheduled ->
                tr(
                    "Title needs ${source.prefixLabel()} at the start.",
                    "El título debe empezar por ${source.prefixLabel()}.",
                )
            source.mode == Mode.SELECT && unscheduled ->
                tr("Waiting for your selection", "Pendiente de tu selección")
            alarm == null || alarm.state == State.CANCELLED -> tr("No alarm set", "Sin alarma")
            else -> alarm.statusText(a.engine().options.hourlyWindow())
        }
    Panel {
        Text(item.title, style = type.titleMedium, fontWeight = FontWeight.SemiBold)
        Hint(day(item.start) + " · " + time)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Illustration(
                if (scheduled) Artwork.DONE else Artwork.EXCLUDE,
                Modifier.size(28.dp),
            )
            Text(
                reason,
                style = type.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (scheduled && alarm.atStartInsteadOfLead) Hint(alarm.leadSummary(a))
        if (unscheduled) {
            val fire =
                CalendarTiming.alertAt(item.start, source.leadSeconds, System.currentTimeMillis())
            val ring = if (fire <= System.currentTimeMillis()) item.start else fire
            val whenText = a.time(ring)
            SoftButton({ e.include(source.id, item) }, Modifier.fillMaxWidth()) {
                Text(
                    tr("Set alarm for $whenText", "Activar alarma a ${las(whenText)}") +
                        otherDay(ring, item.start),
                )
            }
        } else if (scheduled) {
            var editing by rememberEventEditing(alarm)
            CardActions(
                listOfNotNull(
                    editEventAction { editing = !editing }
                        .takeIf { alarm.canEditEvent(System.currentTimeMillis()) },
                    excludeAction(a, alarm),
                ),
            )
            EventAlarmEditor(a, alarm, editing) { editing = false }
        }
    }
}
