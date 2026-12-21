package app.bridgealarm

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

data class PreviewTime(
    val event: Occurrence,
    val fire: Long,
    val previous: Long?,
    val fallback: Boolean,
) {
    val changed
        get() = previous != null && previous != fire
}

data class RuleImpact(
    val times: List<PreviewTime>,
    val removals: List<Occurrence>,
    val filtered: Int,
    val allDay: Int,
    val declined: Int,
) {
    val total
        get() = times.size

    val additions
        get() = times.filter { it.previous == null }.map { it.event }

    val revised
        get() = times.filter { it.changed }
}

// Use the delivery policy itself. In particular, a snooze, exclusion, completed event or
// one-event override cannot silently become a new alarm when the series rule is edited.
fun ruleImpact(
    candidate: Source,
    report: CalendarReport,
    alarms: List<Alarm>,
    now: Long,
): RuleImpact {
    val current = alarms.filter { it.source == candidate.id }.associateBy { it.eventKey() }
    val times = mutableListOf<PreviewTime>()
    val remove = mutableListOf<Occurrence>()
    var filtered = 0
    val preview = report.withAllDayTime(candidate.allDayMinutes, now)
    val included = preview.upcoming.mapTo(hashSetOf()) { it.eventKey() }
    for (date in preview.allDayDates) {
        val old = current[date.eventKey()] ?: continue
        if (old.active && date.eventKey() !in included) {
            val merged =
                Rules.merge(
                    candidate,
                    date.forCalendarTime(candidate.allDayMinutes, java.time.ZoneId.systemDefault()),
                    old,
                    now,
                    "",
                )
            if (merged?.active != true) remove.add(date.copy(start = old.start))
        }
    }
    for (event in preview.upcoming) {
        if (
            event.excluded ||
                event.cancelled ||
                event.missing ||
                (event.allDay && candidate.allDayMinutes !in 0..1439) ||
                event.declined ||
                event.start <= now
        )
            continue
        val old = current[event.eventKey()]
        val next = Rules.merge(candidate, event, old, now, "")
        if (next?.active == true) {
            times.add(
                PreviewTime(
                    event,
                    next.fire,
                    old?.takeIf { it.active }?.fire,
                    next.atStartInsteadOfLead,
                ),
            )
        } else {
            if (old?.active == true) remove.add(event)
            filtered++
        }
    }
    return RuleImpact(
        times.sortedWith(
            compareBy({ it.fire }, { it.event.start }, { it.event.event }, { it.event.slot }),
        ),
        remove,
        filtered,
        preview.allDay,
        preview.declined,
    )
}

internal fun readRuleReport(
    feed: Feed,
    id: String,
    alarms: List<Alarm>,
    now: Long,
): CalendarReport? {
    return try {
        val choice = feed.choices().singleOrNull { it.id == id && it.sync } ?: return null
        val scan = feed.read(choice, now, alarms.filter { it.source == id })
        CalendarReport.from(scan, now).takeUnless { it.seriesUnavailable || it.reduced }
    } catch (_: RuntimeException) {
        null
    }
}

@Composable
fun ReviewCalendarRule(
    a: MainActivity,
    calendar: CalendarChoice,
    localName: String,
    updated: Source,
    initial: RuleImpact?,
    close: () -> Unit,
    apply: () -> Unit,
) {
    // Freeze the visible proposal. New syncs and lead-time boundaries must trigger another review.
    var proposal by remember(updated) { mutableStateOf(initial) }
    var changed by remember(updated) { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun recheck() {
        if (checking) return
        checking = true
        scope.launch {
            val fresh =
                withContext(Dispatchers.IO) {
                    val alarms = a.engine().data.value.alarms
                    val report =
                        readRuleReport(
                            CalendarFeed(a.contentResolver),
                            updated.id,
                            alarms,
                            System.currentTimeMillis(),
                        )
                    report?.let { ruleImpact(updated, it, alarms, System.currentTimeMillis()) }
                }
            checking = false
            if (fresh != null && fresh == proposal) apply()
            else {
                changed = proposal != null && fresh != null
                proposal = fresh
            }
        }
    }
    LaunchedEffect(Unit) { if (initial == null) recheck() }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr("Review alarm times", "Revisar horarios")) },
        text = {
            key(proposal) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(localName, style = type.titleMedium)
                    if (updated.task.canAskForText && updated.phraseStyle.showsLiteralText)
                        Hint(updated.phraseStyle.lockScreenNotice())
                    Hint(
                        updated.mode.label() +
                            if (updated.mode == Mode.PREFIX) " · " + updated.prefixLabel() else "",
                    )
                    if (updated.allDayMinutes in 0..1439) Hint(updated.allDayLabel(a))
                    if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (changed)
                        Text(
                            tr(
                                "The schedule changed. Review these times again.",
                                "El horario cambió. Revisa estas horas de nuevo.",
                            ),
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = colors.error,
                        )
                    val plan = proposal
                    if (plan != null) RuleTimes(a, plan)
                    else if (!checking)
                        Hint(
                            tr(
                                "Couldn’t verify this calendar. Check access and sync. No changes saved.",
                                "No se pudo verificar este calendario. Revisa el acceso y la sincronización. No se guardaron cambios.",
                            ),
                        )
                }
            }
        },
        confirmButton = {
            TextButton({ recheck() }, enabled = !checking) {
                Text(
                    if (proposal == null) tr("Retry", "Reintentar")
                    else tr("Confirm rule", "Confirmar regla"),
                )
            }
        },
        dismissButton = { TextButton(close) { Text(tr("Cancel", "Cancelar")) } },
    )
}

@Composable
private fun RuleTimes(a: MainActivity, plan: RuleImpact) {
    val total = plan.total
    Text(
        if (total == 1) tr("1 upcoming alarm", "1 alarma próxima")
        else tr("$total upcoming alarms", "$total alarmas próximas"),
        style = type.titleMedium,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(tr("Add", "Añadir") + " · " + plan.additions.size)
        Text(tr("Change", "Cambiar") + " · " + plan.revised.size)
        Text(tr("Remove", "Quitar") + " · " + plan.removals.size)
    }
    val first = plan.times.take(3)
    val others = plan.revised - first.toSet()
    var expanded by remember { mutableStateOf(false) }
    val visible = if (expanded) plan.times else first
    visible.forEach { time ->
        HorizontalDivider()
        val before = if (time.changed) a.time(checkNotNull(time.previous)) + " → " else ""
        Text(
            day(time.fire) + " · " + before + a.time(time.fire),
            fontWeight = FontWeight.Bold,
            color = colors.primary,
        )
        val event = time.event
        Hint(event.title + " · " + day(event.start) + " " + a.time(event.start))
        if (time.fallback)
            Hint(
                tr(
                    "The early reminder has passed. Rings at the start.",
                    "Ya pasó el aviso anticipado. Sonará al empezar.",
                ),
            )
    }
    if (total > 3)
        TextButton({ expanded = !expanded }) {
            Text(
                when {
                    expanded -> tr("Show fewer", "Ver menos")
                    others.isNotEmpty() ->
                        tr("See all times and changes", "Ver todas las horas y cambios")
                    else -> tr("See all times", "Ver todas las horas")
                },
            )
        }
    plan.removals.take(if (expanded) plan.removals.size else 3).forEach {
        Hint(
            tr("Remove", "Quitar") +
                " · " +
                it.title +
                " · " +
                day(it.start) +
                " " +
                a.time(it.start),
        )
    }
    if (plan.removals.size > 3 && total <= 3)
        TextButton({ expanded = !expanded }) {
            Text(
                if (expanded) tr("Show fewer", "Ver menos")
                else tr("Show all removals", "Ver todas las eliminaciones"),
            )
        }
    HorizontalDivider()
    Hint(
        tr(
            "Excluded · ${plan.filtered} by rule or choice, ${plan.allDay} all-day, ${plan.declined} declined.",
            "Sin alarma · ${plan.filtered} por regla o elección, ${plan.allDay} de día completo y ${plan.declined} rechazadas.",
        ),
    )
    Hint(
        tr(
            "Only alarms on this phone change. Calendar events stay as they are.",
            "Solo cambian las alarmas del teléfono. No se modifican las citas.",
        ),
    )
}
