package app.bridgealarm

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** The three views of the Calendars tab. The selection is not saved between launches. */
internal enum class CalendarView {
    CATEGORIES,
    AGENDA,
    EVENTS;

    fun label() =
        when (this) {
            CATEGORIES -> tr("Categories", "Categorías")
            AGENDA -> tr("Agenda", "Agenda")
            EVENTS -> tr("By event", "Por evento")
        }
}

/**
 * One calendar event and the alarms of its next occurrence. A repeating event appears once, at
 * its next occurrence; [later] counts the other upcoming occurrences that already have alarms.
 */
internal data class EventGroup(
    val source: String,
    val event: String,
    val title: String,
    val start: Long,
    val rows: List<Alarm>,
    val later: Int,
)

/** [unlinked] alarms still ring, but their event or calendar is no longer on this phone. */
internal data class EventGroups(val linked: List<EventGroup>, val unlinked: List<Alarm>)

/** Only presentation. Nothing here changes, hides or reschedules an alarm. */
internal fun eventGroups(alarms: List<Alarm>, calendars: Set<String>): EventGroups {
    val upcoming = alarms.comingUp().filter { !it.manual && !it.shared && !it.soundTest }
    val (known, unlinked) =
        upcoming.partition { it.source in calendars && it.missingSince == 0L }
    val linked =
        known
            .groupBy { it.source to it.event.ifEmpty { it.id } }
            .map { (key, rows) ->
                // The next occurrence is the earliest event start, not the earliest alarm:
                // a later occurrence with a longer advance can ring first.
                val next = rows.minWith(compareBy(Alarm::start, Alarm::slot, Alarm::id))
                val occurrence =
                    rows
                        .filter { it.slot == next.slot && it.start == next.start }
                        .sortedWith(compareBy(Alarm::fire, Alarm::id))
                EventGroup(
                    source = key.first,
                    event = key.second,
                    title = next.title,
                    start = next.start,
                    rows = occurrence,
                    later = rows.distinctBy { it.slot to it.start }.size - 1,
                )
            }
            .sortedWith(compareBy(EventGroup::start, EventGroup::title, EventGroup::event))
    return EventGroups(linked, unlinked)
}

internal fun LazyListScope.calendarEvents(
    a: MainActivity,
    v: ViewData,
    device: DeviceStatus,
    browse: (String) -> Unit,
    categories: () -> Unit,
) {
    val names = v.calendarLabels
    val groups = eventGroups(v.alarms, names.keys)
    if (groups.linked.isEmpty() && groups.unlinked.isEmpty()) {
        item(key = "events-empty") {
            Panel {
                Info(
                    Icons.Outlined.EventAvailable,
                    if (!device.calendar || v.sources.isEmpty())
                        tr("Connect a calendar", "Conectar un calendario")
                    else tr("No upcoming event alarms", "No hay alarmas de eventos"),
                    tr(
                        "Event alarms appear here, grouped under their event.",
                        "Las alarmas de tus eventos aparecen aquí, agrupadas por evento.",
                    ),
                )
                TextButton(categories) { Text(tr("Show calendars", "Ver calendarios")) }
            }
        }
        return
    }
    for (group in groups.linked) {
        // Length-prefix the source so ids that contain separators can never produce the same key.
        item(key = "event:${group.source.length}:${group.source}:${group.event}") {
            EventCard(a, v, group, names[group.source]?.full) { browse(group.source) }
        }
    }
    if (groups.unlinked.isNotEmpty()) {
        item(key = "events-unlinked") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Section(tr("Unlinked event alarms", "Alarmas sin evento"))
                Hint(
                    tr(
                        "Original event removed or calendar disconnected. These alarms can still ring.",
                        "Evento eliminado o calendario desconectado. Estas alarmas aún pueden sonar.",
                    ),
                )
            }
        }
        items(groups.unlinked.size, key = { "unlinked-" + groups.unlinked[it].id }) { i ->
            val alarm = groups.unlinked[i]
            Panel {
                Info(
                    Icons.Outlined.EventBusy,
                    a.time(alarm.fire) + " · " + alarm.title,
                    day(alarm.fire) + " · " + alarm.statusText(a.engine().options.hourlyWindow()),
                )
            }
        }
    }
}

@Composable
private fun EventCard(
    a: MainActivity,
    v: ViewData,
    group: EventGroup,
    calendar: String?,
    open: () -> Unit,
) {
    val category = v.category(group.source)
    Panel(
        Modifier.clickable(
            role = Role.Button,
            onClickLabel = tr("Open calendar", "Abrir calendario"),
            onClick = open,
        ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (category != null) CategoryBadge(category)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (calendar != null)
                    Text(
                        listOfNotNull(category?.name, calendar).distinct().joinToString(" · "),
                        style = type.labelMedium,
                        color = colors.primary,
                    )
                // No heading here: the whole card is one button, and a heading inside it would
                // make TalkBack announce the full card as a heading.
                Text(
                    group.title,
                    style = type.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Hint(day(group.start) + " · " + a.time(group.start))
                if (group.later > 0)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Outlined.Repeat, null, Modifier.size(16.dp))
                        Hint(
                            tr(
                                "Repeats · ${group.later} more upcoming",
                                "Se repite · ${group.later} más",
                            ),
                        )
                    }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 2.dp))
        for (alarm in group.rows) {
            // Stacked so large text never squeezes the time beside the details.
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Outlined.Alarm, null, tint = colors.primary)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    val ring =
                        if (alarm.fire.localDay() == alarm.start.localDay()) a.time(alarm.fire)
                        else day(alarm.fire) + " · " + a.time(alarm.fire)
                    Text(ring, fontWeight = FontWeight.SemiBold)
                    if (alarm.leadSeconds > 0) Hint(alarm.leadSummary(a))
                    Hint(alarm.challengeLabel() + " · " + alarm.statusText(a.engine().options.hourlyWindow()))
                }
            }
        }
    }
}
