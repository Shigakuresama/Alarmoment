package app.bridgealarm

import android.Manifest
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException

private sealed interface PreviewResult {
    data object Loading : PreviewResult

    data object Failed : PreviewResult

    data class Ready(val preview: AllDayPreview) : PreviewResult
}

private fun LocalDate.previewLabel(): String =
    format(
        DateTimeFormatter.ofPattern(
            if (BridgeLanguage.spanish) "EEE d MMM yyyy" else "EEE, MMM d, yyyy",
            BridgeLanguage.locale,
        ),
    )

/** Opens the sheet. The screen keeps the sheet, so changes to the list don't close it. */
@Composable
internal fun BirthdayButton(open: () -> Unit) {
    TextButton(open, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Icon(Icons.Outlined.Cake, null, Modifier.size(19.dp))
        Spacer(Modifier.width(8.dp))
        Text(tr("Birthday alarms", "Alarmas de cumpleaños"))
    }
}

/** [view] has every calendar, including the ones hidden from the list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BirthdaySheet(
    a: MainActivity,
    view: ViewData,
    hidden: Set<String>,
    show: (String) -> Unit,
    browse: (String) -> Unit,
    close: () -> Unit,
) {
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val calendar = view.choices.find { it.id == chosen && it.sync }
    val result by
        produceState<PreviewResult>(PreviewResult.Loading, calendar?.id, calendar?.local, a.tick) {
            value = PreviewResult.Loading
            val target = calendar ?: return@produceState
            value =
                try {
                    PreviewResult.Ready(
                        BirthdayDiscovery(a.contentResolver)
                            .preview(target, System.currentTimeMillis()),
                    )
                } catch (stopped: CancellationException) {
                    throw stopped
                } catch (_: RuntimeException) {
                    PreviewResult.Failed
                }
        }
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.background,
        dragHandle = null,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                tr("Birthdays", "Cumpleaños"),
                Modifier.weight(1f).semantics { heading() },
                style = type.titleLarge,
            )
            IconButton(close) { Icon(Icons.Outlined.Close, tr("Close", "Cerrar")) }
        }
        LazyColumn(
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "contacts") { ContactBirthdays(a, view) }
            val calendars = view.choices.filter { it.id != CONTACT_BIRTHDAYS }
            if (calendars.isNotEmpty())
                items(birthdayFindings(calendars, hidden), key = { it.state.name }) { finding ->
                    BirthdayFindingCard(a, view, finding, show)
                }
            val readable = calendars.filter { it.sync }
            if (readable.isNotEmpty()) {
                item(key = "preview-heading") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Section(tr("Look inside a calendar", "Mira dentro de un calendario"))
                        Hint(
                            tr(
                                "Birthdays may be all-day events in another calendar. Choose one to see its all-day events. This changes nothing.",
                                "Los cumpleaños pueden ser eventos de todo el día en otro calendario. Elige uno para ver los suyos. Esto no cambia nada.",
                            ),
                        )
                    }
                }
                items(readable, key = { "choice:" + it.id }) { choice ->
                    PickRow(
                        view.labelFor(choice).title,
                        choice.id == chosen,
                        choose = { chosen = choice.id },
                    ) {
                        CalendarMark(choice, view.category(choice.id))
                    }
                }
            }
            if (calendar != null) previewItems(a, view, calendar, result, browse)
        }
    }
}

/** One switch: birthdays in the phone's contacts, including Google Contacts, ring at 9:00. */
@Composable
private fun ContactBirthdays(a: MainActivity, view: ViewData) {
    val allowed = remember(a.tick) { a.has(Manifest.permission.READ_CONTACTS) }
    val connected = view.sources.any { it.id == CONTACT_BIRTHDAYS }
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(asked, allowed, connected) {
        if (asked && allowed) {
            if (!connected) a.engine().connect(birthdaySource())
            asked = false
        }
    }
    Panel {
        if (connected && allowed)
            Info(
                Icons.Outlined.CheckCircle,
                tr("Birthday alarms are on", "Alarmas de cumpleaños activadas"),
                tr(
                    "Each birthday in your contacts gets an alarm. Change the time or turn it off under Birthdays from contacts.",
                    "Cada cumpleaños de tus contactos tiene su alarma. Cambia la hora o desactívala en Cumpleaños de contactos.",
                ),
            )
        else {
            Info(
                Icons.Outlined.Cake,
                tr("From your contacts", "De tus contactos"),
                tr(
                    "An alarm at 9:00 on each birthday, Google Contacts included. Names and dates are read on this phone and never uploaded.",
                    "Una alarma a las 9:00 en cada cumpleaños, incluidos los de Google Contactos. Los nombres y fechas se leen en este teléfono y nunca se suben.",
                ),
            )
            MainButton(
                {
                    asked = true
                    if (!allowed) a.ask(Manifest.permission.READ_CONTACTS)
                },
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(tr("Turn on birthday alarms", "Activar alarmas de cumpleaños"))
            }
        }
    }
}

@Composable
private fun BirthdayFindingCard(
    a: MainActivity,
    view: ViewData,
    finding: BirthdayFinding,
    show: (String) -> Unit,
) {
    val names = finding.calendars.joinToString(" · ") { view.labelFor(it).title }
    Panel {
        when (finding.state) {
            BirthdayState.HIDDEN -> {
                Info(
                    Icons.Outlined.VisibilityOff,
                    tr("Hidden in Alarmoment", "Oculto en Alarmoment"),
                    tr(
                        "You hid this from the list. Show it again here.",
                        "Lo ocultaste de la lista. Puedes mostrarlo aquí.",
                    ),
                )
                for (calendar in finding.calendars) {
                    Text(view.labelFor(calendar).title, style = type.titleSmall)
                    SoftButton(
                        { show(calendar.id) },
                        Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(tr("Show calendar", "Mostrar calendario"))
                    }
                }
            }
            BirthdayState.SYNC_OFF -> {
                Info(
                    Icons.Outlined.SyncDisabled,
                    tr("Sync is off in Android", "Sincronización desactivada en Android"),
                    names,
                )
                Hint(
                    tr(
                        "In Google Calendar, open Settings, choose the calendar and turn on Sync.",
                        "En Google Calendar, abre Ajustes, elige el calendario y activa Sincronizar.",
                    ),
                )
                CalendarLink(a)
                TextButton(
                    { a.settings(Settings.ACTION_SYNC_SETTINGS) },
                    Modifier.fillMaxWidth(),
                ) {
                    Text(tr("Account sync settings", "Sincronización de la cuenta"))
                }
            }
            BirthdayState.AMBIGUOUS_COPIES -> {
                Info(
                    Icons.Outlined.ContentCopy,
                    tr("Duplicate copies found", "Hay copias duplicadas"),
                    names,
                )
                Hint(
                    tr(
                        "Android lists this calendar more than once, so Alarmoment can’t tell which copy is current. Sync the account, or keep only one copy visible in your calendar app.",
                        "Android muestra este calendario más de una vez y Alarmoment no sabe cuál es el actual. Sincroniza la cuenta o deja visible una sola copia en tu app de calendario.",
                    ),
                )
                TextButton(
                    { a.settings(Settings.ACTION_SYNC_SETTINGS) },
                    Modifier.fillMaxWidth(),
                ) {
                    Text(tr("Account sync settings", "Sincronización de la cuenta"))
                }
            }
            BirthdayState.NOT_LISTED -> {
                Info(
                    Icons.Outlined.Cake,
                    tr("No separate Birthdays calendar", "No hay un calendario de Cumpleaños"),
                    tr(
                        "Android hasn’t listed a separate Birthdays calendar for this account.",
                        "Android no muestra un calendario de Cumpleaños independiente para esta cuenta.",
                    ),
                )
                CalendarLink(a)
            }
            BirthdayState.READY ->
                Info(
                    Icons.Outlined.CheckCircle,
                    tr("Birthdays is on this phone", "Cumpleaños está en este teléfono"),
                    tr("Look for it in Calendars: ", "Búscalo en Calendarios: ") + names,
                )
        }
    }
}

private fun LazyListScope.previewItems(
    a: MainActivity,
    view: ViewData,
    calendar: CalendarChoice,
    result: PreviewResult,
    browse: (String) -> Unit,
) {
    when (result) {
        PreviewResult.Loading ->
            item(key = "loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        PreviewResult.Failed ->
            item(key = "failed") {
                Text(
                    tr(
                        "Couldn’t read this calendar. Nothing changed.",
                        "No se pudo leer este calendario. No cambió nada.",
                    ),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = colors.error,
                )
            }
        is PreviewResult.Ready -> {
            val preview = result.preview
            val source = view.sources.find { it.id == calendar.id }
            item(key = "range") { PreviewRange(view, calendar, source, preview, browse) }
            items(preview.entries, key = { "${it.event}:${it.begin}" }) { entry ->
                PreviewEntry(a, view, calendar, source, entry)
            }
        }
    }
}

@Composable
private fun PreviewRange(
    view: ViewData,
    calendar: CalendarChoice,
    source: Source?,
    preview: AllDayPreview,
    browse: (String) -> Unit,
) {
    val from = preview.fromDate.previewLabel()
    val to = preview.toDate.previewLabel()
    val count = preview.entries.size
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(
            Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                when (count) {
                    0 -> tr("No all-day events found", "Sin eventos de todo el día")
                    1 -> tr("1 all-day event", "1 evento de todo el día")
                    else -> tr("$count all-day events", "$count eventos de todo el día")
                } + " · " + view.labelFor(calendar).title,
                style = type.titleMedium,
            )
            Hint(tr("Checked $from to $to", "Revisado del $from al $to"))
            if (preview.truncated)
                Hint(
                    tr(
                        "Only the first $PREVIEW_LIMIT are shown. Later dates weren’t checked.",
                        "Solo se muestran los primeros $PREVIEW_LIMIT. No se revisaron fechas posteriores.",
                    ),
                )
        }
        if (count > 0)
            when {
                source == null ->
                    Hint(
                        tr(
                            "Picking a date connects this calendar for individual selections only.",
                            "Elegir una fecha conecta el calendario solo para selecciones individuales.",
                        ),
                    )
                source.allDayMinutes < 0 -> {
                    Hint(
                        tr(
                            "All-day alarms are off. Pick individual dates below.",
                            "Las alarmas de todo el día están desactivadas. Elige fechas individuales abajo.",
                        ),
                    )
                    SoftButton({ browse(source.id) }, Modifier.fillMaxWidth()) {
                        Text(tr("Open this calendar", "Abrir este calendario"))
                    }
                }
            }
    }
}

@Composable
private fun PreviewEntry(a: MainActivity, view: ViewData, calendar: CalendarChoice, source: Source?, entry: AllDayEntry) {
    val zone = ZoneId.systemDefault()
    val now = a.wallTime
    val ring = source?.let { entry.ringAt(it, now, zone) }
    val loaded = source?.let { entry.loadedIn(view.reports[it.id], zone) }
    val alarm =
        loaded?.let { item ->
            view.alarms.find { it.source == source.id && it.eventKey() == item.eventKey() }
        }
    val scheduled = alarm?.active == true
    Panel {
        Column(Modifier.semantics(mergeDescendants = true) {}) {
            Text(entry.title, style = type.titleSmall)
            Hint(
                listOfNotNull(
                        entry.date.previewLabel(),
                        tr("Repeats", "Se repite").takeIf { entry.repeats },
                        tr("Declined", "Rechazado").takeIf { entry.declined },
                    )
                    .joinToString(" · "),
            )
            if (ring != null && ring > now) {
                val at = a.stamp(alarm?.takeIf { scheduled }?.fire ?: ring)
                Text(
                    when {
                        scheduled -> tr("Alarm set · $at", "Alarma programada · $at")
                        source.mode == Mode.SELECT ->
                            tr("Would ring · $at", "Sonaría · $at")
                        alarm?.state == State.SKIP -> tr("Excluded by you", "Excluido por ti")
                        !source.acceptsTitle(entry.title) ->
                            tr(
                                "Won’t ring · Title needs ${source.prefixLabel()} at the start",
                                "No sonará · El título debe empezar por ${source.prefixLabel()}",
                            )
                        else -> tr("Ring time · $at", "Hora de alarma · $at")
                    },
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = type.bodyMedium,
                )
            }
        }
        if (!entry.declined) {
            var minute by rememberSaveable(entry.event, entry.begin) { mutableIntStateOf(540) }
            val first = entry.date.atTime(minute / 60, minute % 60).atZone(zone).toInstant().toEpochMilli()
            val saved = view.alarms.find { it.source == calendar.id && it.rowId == entry.event &&
                it.slot == (if (entry.repeats) entry.begin else 0L) && it.active }
            if (saved != null) Hint(tr("Alarm set · ", "Alarma programada · ") + a.stamp(saved.fire))
            TextButton({ a.pickMinute(minute) { minute = it } }) {
                Text(tr("Local time · ", "Hora local · ") + minuteLabel(minute))
            }
            if (first > now) SoftButton({ a.engine().pickDate(calendar, entry, minute, false) }) {
                Text(tr("Set only this date · ", "Solo esta fecha · ") + a.stamp(first))
            }
            if (entry.spanEnd > entry.date.toEpochDay() && !entry.repeats) {
                val next = RepeatRule(first, endDay = entry.spanEnd).next(now, zone)
                if (next != null) SoftButton({ a.engine().pickDate(calendar, entry, minute, true) }) {
                    Text(tr("Every day of this event", "Cada día de este evento") +
                        " (${entry.date} – ${LocalDate.ofEpochDay(entry.spanEnd)}) · " + a.stamp(next))
                }
            }
        }
    }
}
