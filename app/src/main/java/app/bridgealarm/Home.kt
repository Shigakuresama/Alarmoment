package app.bridgealarm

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
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import java.time.*

fun day(at: Long): String {
    val date = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
    return when (date) {
        LocalDate.now() -> tr("Today", "Hoy")
        LocalDate.now().plusDays(1) -> tr("Tomorrow", "Mañana")
        else -> date.short()
    }
}

/** A daily alarm's next time looks like right now, so a time on another day also says the day. */
internal fun nextLabel(at: Long, clock: String) =
    if (at.localDay() == LocalDate.now().toEpochDay()) clock else day(at) + " " + clock

/** An alert can ring the evening before its event. Beside the event's date, it then says its own day. */
internal fun otherDay(at: Long, event: Long) =
    if (at.localDay() == event.localDay()) "" else " · " + day(at)

fun State.label() =
    when (this) {
        State.ARMED -> tr("Scheduled", "Programada")
        State.ERROR -> tr("Permission or scheduling error", "Error de permiso o programación")
        State.QUEUED -> tr("Waiting for earlier alarms", "En espera de las anteriores")
        State.DETECTED -> tr("Detected", "Detectada")
        State.SKIP -> tr("Excluded", "Excluida")
        State.MISSED -> tr("Time passed", "Hora pasada")
        State.DONE -> tr("Solved", "Superada")
        State.CANCELLED -> tr("Cancelled", "Cancelada")
        State.PAUSED -> tr("Paused", "En pausa")
        State.RINGING -> tr("Ringing", "Sonando")
    }

internal fun LazyListScope.home(
    a: MainActivity,
    view: ViewData,
    wide: Boolean,
    device: DeviceStatus,
    edit: (Alarm?) -> Unit,
    calendar: () -> Unit,
    browse: (String) -> Unit,
    practice: () -> Unit,
    rehearse: (String) -> Unit,
    model: HomePresentation,
    folds: CategoryFolds,
    drag: CategoryDrag,
    list: LazyListState,
    update: (HomeOptions) -> Unit,
    toggleRepeats: () -> Unit,
    open: (Destination) -> Unit,
    events: () -> Unit,
    eventsMoved: Boolean,
    dismissEventsMoved: () -> Unit,
    firstWeek: FirstWeek,
    incidents: List<DeliveryRecord>,
    checkSound: () -> Unit,
) {
    val options = model.options
    val showRepeats = model.showRepeats
    val schedule = model.schedule
    val next = schedule.next
    // NextActions already displays the illustrated category beside the calendar.
    val nextSource = next?.let { view.calendarLabels[it.source]?.title }
    item(key = "brand") {
        Column {
            BrandHeader(a, open) { edit(null) }
            CheatBanner(a)
            BubbleTally(a)
        }
    }
    if (view.ready) guideItem(a, Destination.ALARMS)
    if (view.ready && eventsMoved)
        item(key = "events-moved") {
            EventsMovedBanner(
                {
                    dismissEventsMoved()
                    events()
                },
                dismissEventsMoved,
            )
        }
    // Never tell a returning user their alarms disappeared while Room is opening.
    if (!view.ready) {
        item {
            Column(Modifier.fillMaxWidth().clip(Shell).background(Ink)) {
                Text(
                    if (view.error.isEmpty())
                        tr("Checking your alarms…", "Consultando tus alarmas…")
                    else view.error,
                    style = type.titleMedium,
                    color = Lavender,
                    modifier = Modifier.padding(23.dp),
                )
                if (view.error.isNotEmpty())
                    SoftButton(
                        { a.engine().refresh() },
                        Modifier.padding(horizontal = 20.dp),
                    ) {
                        Text(tr("Try again", "Reintentar"))
                    }
                Landscape(Modifier.fillMaxWidth())
            }
        }
        return
    }
    if (schedule.attention.isNotEmpty())
        item(key = "needs-action") {
            var details by rememberSaveable { mutableStateOf(false) }
            Attention(a, schedule.attention, device) { details = true }
            if (details) PendingAlarms(a, schedule.attention, view, edit) { details = false }
        }
    // Exact access, Do Not Disturb, volume and over-apps have their own prompts below.
    val risk = if (next != null) device.ringRisk(linked = view.sources.isNotEmpty()) else null
    // First-week check-in: near the top, but never above a "may not ring" warning.
    val ringing = view.ringing.isNotEmpty()
    val checkIn = firstWeek.checkIn
    val ask = checkIn.ask(firstWeek.lastStop(), a.homeNow, ringing)
    val followUp = if (ask == null) checkIn.followUp(ringing) else FollowUp.NONE
    val firstWeekItem: LazyListScope.() -> Unit = {
        if (ask != null) item(key = "check-in") { CheckInCard(a, ask, firstWeek, open) }
        else if (followUp != FollowUp.NONE)
            item(key = "check-in-follow-up") { FollowUpCard(a, followUp, firstWeek, open) }
    }
    if (risk == null) firstWeekItem()
    val fresh =
        view.sources.isEmpty() && schedule.empty && view.alarms.none { it.state == State.PAUSED }
    val test = view.alarms.firstOrNull { it.soundTest }
    val checks = view.alarms.filter { it.awakeRecheck && it.active }
    val openSource: (() -> Unit)? =
        if (
            next != null &&
                !next.shared &&
                !next.manual &&
                (device.calendar || next.source == CONTACT_BIRTHDAYS) &&
                view.calendarReady &&
                nextSource != null &&
                view.sources.any { it.id == next.source }
        )
            ({ browse(next.source) })
        else null
    val calendarsLinked = view.sources.any { it.id != CONTACT_BIRTHDAYS }
    val checkSync =
        view.sources.isNotEmpty() &&
            (view.error.isNotBlank() ||
                (calendarsLinked && (!device.calendar || view.automaticSync == false)))
    val hasTools = fresh || test != null || checkSync || checks.isNotEmpty()
    val tools: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            checks.forEach { AwakeCheckCard(a, it) }
            if (fresh && test == null) {
                FirstAlarm({ edit(null) }, calendar)
                PlainButton(practice, Modifier.fillMaxWidth()) {
                    Illustration(Artwork.PRACTICE, Modifier.size(26.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Practice silently", "Practicar en silencio"))
                }
            }
            if (test != null) SoundTest(a, view, device)
            if (checkSync)
                Panel(Modifier.clickable(onClick = calendar)) {
                    Info(
                        Artwork.CALENDAR,
                        tr("Check calendar sync", "Revisar sincronización"),
                        view.error.ifBlank {
                            tr(
                                "Calendar changes may be missing. Open Calendars to check.",
                                "Quizá falten cambios. Abre Calendarios para revisarlo.",
                            )
                        },
                    ) {
                        Icon(Icons.Outlined.ChevronRight, null)
                    }
                }
        }
    }
    if (
        options.filtered ||
            view.alarms.any {
                !it.soundTest && (it.active || it.reusable || it.state == State.PAUSED)
            }
    )
        item(key = "home-views") { HomeControls(a, view, options, update, events) }
    item(key = "hero") {
        if (!model.featured && next != null)
            NextStrip(a, view, next, model.nextOutside) { update(options.clearFilter()) }
        else {
            // The hero passes its own clock, the same one behind its "In X" line.
            val mascot = { now: Long -> mascotFor(view.alarms, next, now) }
            if (wide && hasTools)
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Box(Modifier.weight(1f)) {
                        Hero(a, view, next, nextSource, openSource, edit, rehearse, mascot = mascot)
                    }
                    Box(Modifier.weight(1f)) { tools() }
                }
            else Hero(a, view, next, nextSource, openSource, edit, rehearse, wide, mascot)
        }
    }
    if (risk != null) {
        item(key = "ring-risk") { RingRiskBanner(a, risk, device) }
        firstWeekItem()
    }
    val soundRisks = SoundReadiness.evaluate(a.alarmLevel.state)
    if (next != null && soundRisks.isNotEmpty())
        item(key = "sound-warning") { SoundRiskBanner(soundRisks.size, checkSound) }
    if (incidents.isNotEmpty())
        item(key = "delivery-summary") {
            DeliverySummary(a, incidents, view.alarms, checkSound) { open(Destination.SETUP) }
        }
    // Without Display over other apps, Android shows only an alert while the phone is in use.
    if (next != null && device.canAlert && device.overAppsWanted)
        item(key = "over-apps") { OverAppsPrompt(a) }
    if ((!wide || !model.featured) && hasTools) item(key = "home-tools") { tools() }
    if (model.noMatches && options.filtered)
        item(key = "empty-filter") {
            Panel {
                Text(
                    tr("No matching alarms", "No hay alarmas con estos filtros"),
                    style = type.titleMedium,
                )
                PlainButton({ update(options.clearFilter()) }) {
                    Text(tr("Show all", "Ver todas"))
                }
            }
        }
    if (
        model.upcomingCount > 0 ||
            model.hiddenDates > 0 ||
            (schedule.empty && view.sources.isNotEmpty() && !options.filtered)
    ) {
        if (model.upcomingCount > 0 && options.layout == AlarmLayout.CARDS && !options.grouped)
            item(key = "upcoming-heading") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Section(tr("Coming up", "Próximas")) }
                    Text(
                        model.upcomingCount.toString(),
                        style = type.titleMedium,
                        color = colors.primary,
                    )
                }
            }
        if (schedule.empty)
            item {
                Panel {
                    Hint(
                        tr(
                            "No upcoming alarms. Check the events on this phone or review your calendar rules.",
                            "Sin alarmas próximas. Revisa los eventos del teléfono o las reglas de tus calendarios.",
                        ),
                    )
                    PlainButton(onClick = calendar) {
                        Text(tr("Review calendars", "Revisar calendarios"))
                    }
                }
            }
        if (model.hiddenDates > 0)
            item(key = "series-overview") {
                PlainButton(onClick = toggleRepeats) {
                    Text(
                        if (showRepeats) tr("Show next date only", "Ver solo la próxima fecha")
                        else tr("Show all repeat dates", "Ver todas las repeticiones"),
                    )
                    if (!showRepeats) Text("  +${model.hiddenDates}")
                    Icon(
                        if (showRepeats) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        null,
                    )
                }
            }
        val grouped = options.grouped
        // How many rows are open under each heading, in the order shown.
        val open = model.upcoming.associate { it.id to if (it.id in folds.ids) 0 else it.rows.size }
        if (grouped && open.size > 1)
            item(key = "category-controls") {
                CategoryControls(open.size, folds.ids.containsAll(open.keys), !drag.used) {
                    folds.toggleAll(open.keys)
                }
            }
        for (section in model.upcoming) {
            if (grouped) {
                val id = section.id
                val collapsed = drag.id != null || id in folds.ids
                stickyHeader(key = categoryKey(id)) { index ->
                    CategoryHeading(a, section, collapsed, drag, list, model.places, open) {
                        // Keep a pinned heading in place when its visible rows disappear.
                        if (index < list.firstVisibleItemIndex) list.requestScrollToItem(index)
                        folds.toggle(id)
                    }
                }
                if (collapsed) continue
            }
            homeRows(a, section.rows, options, view, edit, rehearse, next?.id)
        }
        // Release the last sticky heading before unrelated alarms and history.
        if (
            grouped &&
                model.upcoming.isNotEmpty() &&
                (model.excluded.isNotEmpty() ||
                    model.paused.isNotEmpty() ||
                    model.recent.isNotEmpty())
        )
            stickyHeader(key = "category-end") { Spacer(Modifier) }
    }
    if (model.excluded.isNotEmpty()) {
        item(key = "excluded-heading") { Section(tr("Excluded events", "Eventos excluidos")) }
        homeRows(a, model.excluded, options, view, edit)
    }
    if (model.paused.isNotEmpty()) {
        item(key = "paused-heading") { Section(tr("Paused", "En pausa")) }
        homeRows(a, model.paused, options, view, edit)
    }
    recentAlarms(a, model.recent, folds, edit)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PendingAlarms(
    a: MainActivity,
    alarms: List<Alarm>,
    view: ViewData,
    edit: (Alarm?) -> Unit,
    close: () -> Unit,
) {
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
                tr("Pending alarms", "Alarmas pendientes"),
                Modifier.weight(1f),
                style = type.titleLarge,
            )
            IconButton(close) { Icon(Icons.Outlined.Close, tr("Close", "Cerrar")) }
        }
        LazyColumn(
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(alarms, key = { it.id }) { row ->
                AlarmRow(
                    a,
                    row,
                    view,
                    edit = { alarm ->
                        close()
                        edit(alarm)
                    },
                    duplicate = { alarm ->
                        close()
                        a.startDuplicate(alarm)
                    },
                )
            }
        }
    }
}
