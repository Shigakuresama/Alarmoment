package app.bridgealarm

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.*
import java.time.format.DateTimeFormatter

fun day(at: Long): String {
    val date = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
    return when (date) {
        LocalDate.now() -> tr("Today", "Hoy")
        LocalDate.now().plusDays(1) -> tr("Tomorrow", "Mañana")
        else ->
            date.format(
                DateTimeFormatter.ofPattern(
                    if (BridgeLanguage.spanish) "EEE d MMM" else "EEE, MMM d",
                    BridgeLanguage.locale,
                ),
            )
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
                    FilledTonalButton(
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
                TextButton(practice, Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Extension, null)
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Practice silently", "Practicar en silencio"))
                }
            }
            if (test != null) SoundTest(a, view, device)
            if (checkSync)
                Panel(Modifier.clickable(onClick = calendar)) {
                    Info(
                        Icons.Outlined.SyncProblem,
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
            NextStrip(a, next, model.nextOutside) { update(options.clearFilter()) }
        else {
            // The hero passes its own clock, the same one behind its "In X" line.
            val mascot = { now: Long -> mascotFor(view.alarms, next, now) }
            if (wide && hasTools)
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Box(Modifier.weight(1f)) {
                        Hero(a, next, nextSource, openSource, edit, rehearse, mascot = mascot)
                    }
                    Box(Modifier.weight(1f)) { tools() }
                }
            else Hero(a, next, nextSource, openSource, edit, rehearse, wide, mascot)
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
                TextButton({ update(options.clearFilter()) }) {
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
                    TextButton(onClick = calendar) {
                        Text(tr("Review calendars", "Revisar calendarios"))
                    }
                }
            }
        if (model.hiddenDates > 0)
            item(key = "series-overview") {
                TextButton(onClick = toggleRepeats) {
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
        if (grouped && model.upcoming.size > 1) {
            val ids = model.upcoming.mapTo(mutableSetOf()) { it.category?.id.orEmpty() }
            item(key = "category-controls") {
                CategoryControls(ids.size, folds.ids.containsAll(ids)) { folds.toggleAll(ids) }
            }
        }
        for (section in model.upcoming) {
            if (grouped) {
                val id = section.category?.id.orEmpty()
                val collapsed = id in folds.ids
                stickyHeader(key = "category:$id") { index ->
                    CategoryHeading(a, section, collapsed) {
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
    recentAlarms(a, model.recent, edit)
}

/** A busy calendar must not push a personal alarm out of the editable list. */
internal fun List<Alarm>.recentAlarms(): List<Alarm> {
    val finished = filter {
        it.state == State.DONE || it.state == State.MISSED
    }
        .filterNot { it.soundTest || it.awakeRecheck }
        .sortedByDescending { it.fire }
    val others = finished.filterNot { it.manual }.take(5).mapTo(mutableSetOf()) { it.id }
    return finished.filter { it.manual || it.id in others }
}

private fun LazyListScope.recentAlarms(
    a: MainActivity,
    recent: List<Alarm>,
    edit: (Alarm?) -> Unit,
) {
    if (recent.isEmpty()) return
    item(key = "recent-heading") { Section(tr("Recent", "Recientes")) }
    items(recent, key = { "recent:" + it.id }) { alarm ->
        Panel {
            Info(
                if (alarm.state == State.DONE) Icons.Outlined.CheckCircle
                else Icons.Outlined.History,
                alarm.title,
                day(alarm.fire) + " · " + a.time(alarm.fire) + " · " + alarm.statusText(a.engine().options.hourlyWindow()),
            )
            if (alarm.reusable)
                FilledTonalButton({ edit(alarm) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Edit & reuse", "Editar y reutilizar"))
                }
        }
    }
}

internal fun Alarm.challengeLabel() =
    if (friend) tr("Friend code", "Código de amigo") else challenge().label()

fun Alarm.leadSummary(a: android.content.Context): String {
    val target =
        if (fire.localDay() == start.localDay()) a.time(start)
        else day(start) + " · " + a.time(start)
    val event =
        when {
            manual -> tr("Target ", "Hora elegida ") + target
            shared -> tr("Group time ", "Hora del grupo ") + target
            else -> tr("Event at ", "Evento a las ") + target
        }
    val amount = advanceLabel(leadSeconds)
    return when {
        atStartInsteadOfLead ->
            tr(
                "At start · The $amount reminder had passed",
                "Al empezar · Pasó el aviso de $amount",
            )
        leadSeconds > 0 -> event + "  ·  " + earlyLabel(leadSeconds)
        else -> event
    }
}

@Composable
internal fun AlarmRow(
    a: MainActivity,
    alarm: Alarm,
    view: ViewData,
    edit: (Alarm?) -> Unit,
    rehearse: ((String) -> Unit)? = null,
    duplicate: (Alarm) -> Unit = { a.startDuplicate(it) },
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val lockNow = LocalLockNow.current
    Panel(Modifier.clickable { open = !open }) {
        Info(
            when {
                alarm.friend -> Icons.Outlined.Handshake
                alarm.shared -> Icons.Outlined.Group
                alarm.manual -> Icons.Outlined.Alarm
                alarm.source == CONTACT_BIRTHDAYS -> Icons.Outlined.Cake
                else -> Icons.Outlined.DateRange
            },
            a.time(alarm.fire) + " · " + alarm.title,
            (if (alarm.state == State.PAUSED) alarm.pattern().label() else day(alarm.fire)) +
                " · " +
                alarm.challengeLabel() +
                " · " +
                alarm.statusText(a.engine().options.hourlyWindow()) +
                view.alarmSourceText(alarm)?.let { "  ·  $it" }.orEmpty(),
            alarm.manual,
            category = view.category(alarm),
        ) {
            if (alarm.editsLocked(lockNow)) LockMark(a, alarm)
            else if (alarm.editableFor(null))
                IconButton({ edit(alarm) }) {
                    Icon(
                        Icons.Outlined.Edit,
                        tr("Edit ${alarm.title}", "Editar ${alarm.title}"),
                        tint = colors.primary,
                    )
                }
            Icon(
                if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                tr("Options", "Opciones"),
            )
        }
        CompletionNote(a, alarm)
        EditGraceNote(a, alarm)
        PausedNote(a, alarm)
        if (alarm.manual && alarm.canUndoSkip(a.wallTime))
            Hint(tr("Next occurrence skipped", "Omitida la próxima repetición"))
        if (alarm.active && alarm.leadSeconds > 0 && alarm.snoozes == 0) {
            Text(alarm.leadSummary(a), color = colors.primary, style = type.labelLarge)
        }
        AnimatedVisibility(open) {
            Options(a, alarm, edit, rehearse, duplicate, rowEdits = true)
        }
    }
}

@Composable
internal fun Options(
    a: MainActivity,
    alarm: Alarm,
    edit: (Alarm?) -> Unit,
    rehearse: ((String) -> Unit)?,
    duplicate: (Alarm) -> Unit = { a.startDuplicate(it) },
    // The card these open from already has a pencil.
    rowEdits: Boolean = false,
) {
    val e = a.engine()
    var deleting by rememberSaveable(alarm.id) { mutableStateOf(false) }
    if (deleting) DeleteAlarmDialog(a, alarm.id) { deleting = false }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalDivider()
        if (!alarm.manual && alarm.armed >= alarm.detected && alarm.state == State.ARMED) {
            Hint(tr("Detected on phone · ", "Detectada en el teléfono · ") + a.time(alarm.detected))
        }
        if (alarm.soundTest) {
            OutlinedButton({ e.cancelSoundTest() }) { Text(tr("Cancel test", "Cancelar prueba")) }
            return@Column
        }
        if (alarm.awakeRecheck) {
            if (alarm.awakeConfirmable)
                FilledTonalButton(
                    { e.confirmAwake(alarm.id, alarm.detected) },
                    Modifier.fillMaxWidth(),
                ) {
                    Text(tr("I’m up", "Ya me levanté"))
                }
            return@Column
        }
        if (alarm.friend) {
            Hint(
                tr(
                    "Your friend will receive a code request at the alarm time. A backup phrase and safety stop are available when you wake.",
                    "Tu amigo recibirá un aviso a la hora de la alarma. Tendrás una frase alternativa y una parada segura.",
                ),
            )
            return@Column
        }
        if (alarm.manual || alarm.active) CardFacts(a, alarm)
        val actions = mutableListOf<CardAction>()
        if (rehearse != null && alarm.active) {
            if (alarm.challenge() == Task.PHRASE) {
                val view by e.data.collectAsStateWithLifecycle()
                val rule = view.sources.firstOrNull { it.id == alarm.source }
                val smart =
                    alarm.phraseMode == ManualPhrase.SMART || rule?.phraseStyle == PhraseStyle.SMART
                if (smart) {
                    val ai = aiPhrases(a, alarm, rule)
                    val nextAi = ai?.next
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
                                    if (nextAi == null) tr("Smart text", "Texto inteligente")
                                    else tr("Next AI phrase", "Próxima frase de IA"),
                                    style = type.labelMedium,
                                )
                            }
                            Text(
                                nextAi ?: alarm.phrase,
                                style = type.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (nextAi != null)
                                Text(
                                    ai.used.lastOrNull()?.let {
                                        tr("Last time: “$it”", "La última vez: «$it»")
                                    }
                                        ?: tr(
                                            "It changes every time it rings.",
                                            "Cambia cada vez que suena.",
                                        ),
                                    style = type.bodyMedium,
                                )
                        }
                    }
                    if (nextAi != null)
                        AiReport(
                            a,
                            "phrase",
                            listOfNotNull(nextAi, ai.used.lastOrNull()).joinToString("\n"),
                        )
                } else {
                    if (rule != null)
                        Hint(
                            tr("Typing challenge", "Reto de escritura") +
                                " · " +
                                rule.phraseStyle.label(),
                        )
                    Text(alarm.phrase, style = type.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (rule?.phraseStyle == PhraseStyle.CALENDAR)
                        UseEventTitles(e, rule, alarm.title)
                }
            }
            actions +=
                CardAction(
                    Icons.Outlined.Extension,
                    tr("Practice", "Practicar"),
                    tr("Practice saved challenge", "Practicar reto guardado"),
                ) {
                    rehearse(alarm.id)
                }
        }
        if (alarm.shared) {
            CardActions(actions)
            GroupReminderEditor(a, alarm)
            Hint(
                tr(
                    "This alarm comes from Groups. Snooze and stop affect this phone only.",
                    "Esta alarma viene de Grupos. Posponer y detener solo afectan a este teléfono.",
                ),
            )
            return@Column
        }
        val lockNow = LocalLockNow.current
        var ending: CardAction? = null
        if (alarm.repeats) {
            if (!alarm.manual) Hint(tr("Alarmoment repeat · Calendar unchanged", "Repetición en Alarmoment · No cambia tu calendario"))
            if (alarm.canStopSeriesEarly(lockNow)) {
                var confirm by rememberSaveable(alarm.id) { mutableStateOf(false) }
                val label = tr("Stop repeating", "Detener repetición")
                ending =
                    CardAction(Icons.Outlined.SyncDisabled, tr("End repeat", "No repetir"), label) {
                        confirm = true
                    }
                if (confirm) AlertDialog(onDismissRequest = { confirm = false },
                    title = { Text("$label?") },
                    text = { Text(tr("All future rings will stop.", "Se cancelarán las próximas alarmas.")) },
                    confirmButton = { TextButton({ confirm = false; e.stopRepeating(alarm.id) }) { Text(label) } },
                    dismissButton = { TextButton({ confirm = false }) { Text(tr("Cancel", "Cancelar")) } })
            }
            if (!alarm.manual && alarm.canSkipSingleRing(lockNow))
                actions +=
                    CardAction(Icons.Outlined.SkipNext, tr("Skip", "Omitir"), alarm.skipLabel(a)) {
                        e.skipNext(alarm.id)
                    }
        }
        if (alarm.manual && alarm.editsLocked(lockNow)) {
            Hint(alarm.lockNote(lockNow))
            ending?.let { actions += it }
            CardActions(actions)
            return@Column
        }
        if (alarm.manual) {
            val expired = alarm.state == State.PAUSED && alarm.expiredDate(a.wallTime)
            if (expired)
                Hint(
                    tr(
                        "Edit the date to resume this alarm.",
                        "Edita la fecha para reactivar esta alarma.",
                    ),
                )
            if (!rowEdits || !alarm.editableFor(null))
                actions +=
                    CardAction(
                        Icons.Outlined.Edit,
                        tr("Edit", "Editar"),
                        tr("Edit alarm", "Editar alarma"),
                    ) {
                        edit(alarm)
                    }
            val paused = alarm.pausedOn(a.wallTime)
            if (alarm.repeats && alarm.active && alarm.snoozes == 0 && !paused) {
                val undo = alarm.canUndoSkip(a.wallTime)
                actions +=
                    CardAction(
                        if (undo) Icons.Outlined.Restore else Icons.Outlined.SkipNext,
                        if (undo) tr("Undo skip", "Deshacer") else tr("Skip", "Omitir"),
                        if (undo) tr("Undo skip", "Deshacer omisión") else alarm.skipLabel(a),
                    ) {
                        e.skipNext(alarm.id)
                    }
            }
            val resume = alarm.state == State.PAUSED
            actions +=
                CardAction(
                    if (resume) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                    if (resume) tr("Resume", "Reactivar") else tr("Pause", "Pausar"),
                    if (resume) tr("Resume alarm", "Reactivar alarma")
                    else tr("Pause alarm", "Pausar alarma"),
                    enabled = !expired,
                ) {
                    e.enabled(alarm.id, resume)
                }
            if (alarm.pausable && alarm.active && alarm.snoozes == 0)
                actions +=
                    CardAction(
                        Icons.Outlined.EventBusy,
                        if (paused) tr("Change date", "Cambiar fecha")
                        else tr("Until…", "Hasta…"),
                        if (paused) tr("Change pause date", "Cambiar fecha de pausa")
                        else tr("Pause until…", "Pausar hasta…"),
                    ) {
                        a.choosePauseDate(alarm)
                    }
            // Opens an unsaved draft. Nothing is stored until Save copy.
            if (alarm.duplicable)
                actions +=
                    CardAction(
                        Icons.Outlined.ContentCopy,
                        tr("Copy", "Duplicar"),
                        tr("Duplicate", "Duplicar"),
                    ) {
                        duplicate(alarm)
                    }
            ending?.let { actions += it }
            actions +=
                CardAction(
                    Icons.Outlined.Delete,
                    tr("Delete", "Eliminar"),
                    tr("Delete alarm", "Eliminar alarma"),
                    destructive = true,
                ) {
                    deleting = true
                }
        } else {
            ending?.let { actions += it }
            if (!alarm.active || alarm.leadSeconds == 0 || alarm.snoozes > 0)
                Hint(alarm.leadSummary(a))
            val skipped = alarm.state == State.SKIP
            actions +=
                CardAction(
                    if (skipped) Icons.Outlined.CheckCircle else Icons.Outlined.Block,
                    if (skipped) tr("Enable", "Activar") else tr("Exclude", "Excluir"),
                    if (skipped) tr("Enable alarm", "Activar alarma")
                    else tr("Exclude this event", "Excluir este evento"),
                ) {
                    e.modify(alarm.id, !skipped)
                }
        }
        CardActions(actions)
        if (!alarm.manual) EventAlarmEditor(a, alarm)
    }
}

/** How often it repeats and why it rings then, on one line. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardFacts(a: MainActivity, alarm: Alarm) {
    var why by rememberSaveable(alarm.id) { mutableStateOf(false) }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (alarm.manual)
            Surface(color = colors.secondaryContainer, shape = CircleShape) {
                Row(
                    Modifier.heightIn(min = 32.dp).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Outlined.Repeat, null, Modifier.size(16.dp))
                    Text(alarm.repeatLabel(), style = type.labelLarge)
                }
            }
        if (alarm.active)
            TextButton({ why = !why }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Icon(Icons.Outlined.Info, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("Why this time?", "¿Por qué a esta hora?"))
            }
    }
    AnimatedVisibility(why && alarm.active) { TimeReason(a, alarm) }
}

/** Shown in place of the edit button while an alarm's edits are locked. */
@Composable
internal fun LockMark(a: MainActivity, alarm: Alarm) {
    val note = alarm.lockNote(a.wallTime)
    Icon(
        Icons.Outlined.Lock,
        note,
        Modifier.padding(12.dp).size(21.dp).semantics { contentDescription = note },
        tint = colors.primary,
    )
}

@Composable
internal fun TimeReason(a: MainActivity, alarm: Alarm) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val at = a.stamp(alarm.fire)
        val event = a.time(alarm.start)
        val advance = advanceLabel(alarm.leadSeconds)
        val whyText =
            when {
                alarm.snoozes > 0 ->
                    tr(
                        "Snoozed on this phone. Next alarm · $at",
                        "Pospuesta en este teléfono. Próxima alarma · $at",
                    )
                alarm.isHourly -> AlarmScheduleSummary(alarm, a).text
                alarm.manual -> alarm.pattern().label() + " · $at · " + ZoneId.systemDefault().id
                alarm.shared && alarm.custom && !alarm.atStartInsteadOfLead ->
                    tr(
                        "This phone rings at $at. The group time is $event.",
                        "Este teléfono sonará a las $at. La hora del grupo es $event.",
                    )
                alarm.shared && alarm.leadSeconds == 0 ->
                    tr(
                        "Group time in your time zone · $at",
                        "Hora del grupo en tu zona horaria · $at",
                    )
                alarm.atStartInsteadOfLead ->
                    tr(
                        "The $advance reminder had already passed when this phone checked. Ringing at the event start, $event.",
                        "El aviso de $advance ya había pasado. Sonará al comenzar la cita, $event.",
                    )
                alarm.leadSeconds > 0 ->
                    tr(
                        "The event starts at $event. Your rule sets the alarm $advance earlier.",
                        "Tu regla programa la alarma $advance antes de la cita de las $event.",
                    )
                else ->
                    tr(
                        "This calendar rings at the event start, $event.",
                        "Este calendario suena al comenzar la cita, $event.",
                    )
            }
        Hint(whyText)
        if (!alarm.manual && !alarm.shared && alarm.state == State.ARMED) {
            val view by a.engine().data.collectAsStateWithLifecycle()
            CalendarReceipt(a, alarm, view)
        }
    }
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
