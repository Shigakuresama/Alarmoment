package app.bridgealarm

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.ZoneId

/** Something worth knowing about an alarm: a small picture and a few words. */
internal data class AlarmFact(val art: Artwork, val text: String)

internal fun Alarm.challengeLabel() =
    if (friend) tr("Friend code", "Código de amigo") else challenge().label()

/** What the picture in a card's corner stands for. A random challenge stays a surprise. */
internal fun Alarm.challengeName(ai: Boolean): String =
    tr("Challenge: ", "Reto: ") +
        (if (friend) challengeLabel() else task.label()) +
        if (ai) " · " + tr("AI phrasing", "Frases con IA") else ""

/** Shown when no category gives the alarm its own picture. */
internal val Alarm.kindArt: Artwork
    get() =
        when {
            friend -> Artwork.HIGH_FIVE
            shared -> Artwork.PEOPLE
            manual -> Artwork.CLOCK
            source == CONTACT_BIRTHDAYS -> Artwork.CAKE
            else -> Artwork.CALENDAR
        }

/** The day, then only what is out of the ordinary, then where the alarm comes from. */
internal fun Alarm.cardDetails(quiet: LocalMinuteWindow?, source: String?): String =
    listOfNotNull(
            when {
                state != State.PAUSED -> day(fire)
                repeats -> null
                else -> Pattern.ONCE.label()
            },
            statusText(quiet).takeUnless { state == State.ARMED && snoozes == 0 },
            if (shared && !friend) tr("Shared", "Compartida") else null,
            source,
        )
        .joinToString(" · ")

/** The moment the alarm is about. [time] writes a clock time the way this phone does. */
private fun Alarm.targetText(time: (Long) -> String): String {
    val clock = time(start)
    val sameDay = fire.localDay() == start.localDay()
    val target = if (sameDay) clock else day(start) + " · " + clock
    return when {
        manual -> tr("Target ", "Hora elegida ") + target
        shared -> tr("Group time ", "Hora del grupo ") + target
        sameDay -> tr("Event at $clock", "Evento a ${las(clock)}")
        else -> tr("Event", "Evento") + " · " + target
    }
}

private fun Alarm.passedLead(): String {
    val amount = advanceLabel(leadSeconds)
    return tr("At start · The $amount reminder had passed", "Al empezar · Pasó el aviso de $amount")
}

internal fun Alarm.facts(time: (Long) -> String): List<AlarmFact> = buildList {
    if ((active || state == State.SKIP) && leadSeconds > 0 && snoozes == 0) {
        if (atStartInsteadOfLead) add(AlarmFact(Artwork.EVENT, passedLead()))
        else {
            add(AlarmFact(Artwork.EVENT, targetText(time)))
            add(AlarmFact(Artwork.HOURGLASS, earlyLabel(leadSeconds)))
        }
    }
    if (repeats) add(AlarmFact(Artwork.REPEAT, repeatLabel()))
}

fun Alarm.leadSummary(a: Context): String =
    when {
        atStartInsteadOfLead -> passedLead()
        leadSeconds > 0 -> targetText(a::time) + "  ·  " + earlyLabel(leadSeconds)
        else -> targetText(a::time)
    }

/** The facts share a line while they fit. */
@Composable
internal fun AlarmFacts(facts: List<AlarmFact>, modifier: Modifier = Modifier) {
    if (facts.isEmpty()) return
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (fact in facts) NoteLine(fact.art, fact.text, colors.onSurface)
    }
}

/** A short line about an alarm that starts with a small picture. */
@Composable
internal fun NoteLine(
    art: Artwork,
    text: String,
    color: androidx.compose.ui.graphics.Color = colors.primary,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Illustration(art, Modifier.size(24.dp))
        Text(text, style = type.labelLarge, color = color)
    }
}

/** What happened to this alarm and what holds it back, in the order they matter. */
@Composable
internal fun AlarmNotes(a: MainActivity, alarm: Alarm) {
    CompletionNote(a, alarm)
    EditGraceNote(a, alarm)
    PausedNote(a, alarm)
    if (alarm.manual && alarm.canUndoSkip(a.wallTime))
        NoteLine(Artwork.SKIP, tr("Next occurrence skipped", "Omitida la próxima repetición"))
}

@Composable
internal fun AlarmRow(
    a: MainActivity,
    alarm: Alarm,
    view: ViewData,
    edit: (Alarm?) -> Unit,
    rehearse: ((String) -> Unit)? = null,
    // The heading above already shows the category's picture and name.
    underCategory: Boolean = false,
    duplicate: (Alarm) -> Unit = { a.startDuplicate(it) },
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val category = view.category(alarm)
    val rule = view.sources.firstOrNull { it.id == alarm.source }
    Panel(
        Modifier.clickable(onClickLabel = tr("Alarm options", "Opciones de alarma")) { open = !open },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CardTop(
                a.time(alarm.fire),
                alarm.title,
                picture =
                    when {
                        category == null -> {
                            { Illustration(alarm.kindArt, Modifier.size(46.dp)) }
                        }
                        underCategory -> null
                        else -> {
                            { CategoryBadge(category) }
                        }
                    },
            ) {
                ChallengeMark(alarm, aiPhrasing(a, alarm, rule))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Hint(
                        alarm.cardDetails(
                            a.engine().options.hourlyWindow(),
                            view.alarmSourceText(alarm, underCategory),
                        ),
                    )
                    AlarmFacts(alarm.facts(a::time))
                }
                EditMark(a, alarm, edit)
                OptionsChevron(open)
            }
        }
        AlarmNotes(a, alarm)
        AnimatedVisibility(open) {
            Options(a, alarm, edit, rehearse, duplicate, rowEdits = true)
        }
    }
}

/** The time leads. Large text gets the full width, so an hour is never split in two. */
@Composable
private fun CardTop(
    time: String,
    title: String,
    picture: (@Composable () -> Unit)?,
    mark: @Composable () -> Unit,
) {
    val words: @Composable (Modifier) -> Unit = {
        Column(it) {
            Text(time, style = type.headlineSmall, fontWeight = FontWeight.Bold)
            Text(title, style = type.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
    if (picture != null && LocalDensity.current.fontScale > 1.25f)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                picture()
                mark()
            }
            words(Modifier.fillMaxWidth())
        }
    else
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            picture?.invoke()
            words(Modifier.weight(1f))
            mark()
        }
}

/** A button still takes touches [by] above and below the height it adds to its row. */
private fun Modifier.reach(by: Dp) = layout { measurable, constraints ->
    val button = measurable.measure(constraints)
    val extra = by.roundToPx()
    layout(button.width, (button.height - 2 * extra).coerceAtLeast(0)) { button.place(0, -extra) }
}

/** The pencil, or the lock while edits wait. Calendar and group alarms are edited in their options. */
@Composable
internal fun EditMark(a: MainActivity, alarm: Alarm, edit: (Alarm?) -> Unit) {
    if (alarm.editsLocked(LocalLockNow.current)) LockMark(a, alarm, Modifier.reach(9.dp))
    else if (alarm.editableFor(null)) {
        val label = tr("Edit ${alarm.title}", "Editar ${alarm.title}")
        IconButton(
            { edit(alarm) },
            Modifier.reach(9.dp).semantics { contentDescription = label },
        ) {
            Illustration(Artwork.PENCIL, Modifier.size(30.dp))
        }
    }
}

@Composable
internal fun OptionsChevron(open: Boolean) {
    Icon(
        if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
        tr("Options", "Opciones"),
        tint = colors.onSurfaceVariant,
    )
}

/** Shown in place of the edit button while an alarm's edits are locked. */
@Composable
internal fun LockMark(
    a: MainActivity,
    alarm: Alarm,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
) {
    val note = alarm.lockNote(a.wallTime)
    Box(modifier.padding(10.dp).semantics { contentDescription = note }) {
        Illustration(Artwork.PADLOCK, Modifier.size(size))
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
        if (alarm.soundTest) {
            SoftButton({ e.cancelSoundTest() }) { Text(tr("Cancel test", "Cancelar prueba")) }
            return@Column
        }
        if (alarm.awakeRecheck) {
            if (alarm.awakeConfirmable)
                SoftButton(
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
        if (alarm.active) WhyThisTime(a, alarm)
        val actions = mutableListOf<CardAction>()
        if (rehearse != null && alarm.active) {
            if (alarm.challenge() == Task.PHRASE) AlarmPhrase(a, alarm)
            actions +=
                CardAction(
                    Artwork.PRACTICE,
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
        val ending = endRepeat(a, alarm, lockNow)
        if (alarm.manual && alarm.editsLocked(lockNow)) {
            Hint(alarm.lockNote(lockNow))
            CardActions(actions + listOfNotNull(ending))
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
                        Artwork.PENCIL,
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
                        if (undo) Artwork.UNDO else Artwork.SKIP,
                        if (undo) tr("Undo skip", "Deshacer") else tr("Skip", "Omitir"),
                        if (undo) tr("Undo skip", "Deshacer omisión") else alarm.skipLabel(a),
                    ) {
                        e.skipNext(alarm.id)
                    }
            }
            val resume = alarm.state == State.PAUSED
            actions +=
                CardAction(
                    if (resume) Artwork.PLAY else Artwork.PAUSE,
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
                        Artwork.PAUSE_UNTIL,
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
                        Artwork.COPY,
                        tr("Copy", "Duplicar"),
                        tr("Duplicate", "Duplicar"),
                    ) {
                        duplicate(alarm)
                    }
            if (ending != null) actions += ending
            actions +=
                CardAction(
                    Artwork.TRASH,
                    tr("Delete", "Eliminar"),
                    tr("Delete alarm", "Eliminar alarma"),
                    destructive = true,
                ) {
                    deleting = true
                }
            CardActions(actions)
        } else {
            var editing by rememberEventEditing(alarm)
            if (alarm.canEditEvent(System.currentTimeMillis()))
                actions += editEventAction { editing = !editing }
            if (alarm.canSkipSingleRing(lockNow))
                actions +=
                    CardAction(Artwork.SKIP, tr("Skip", "Omitir"), alarm.skipLabel(a)) {
                        e.skipNext(alarm.id)
                    }
            if (ending != null) actions += ending
            actions += excludeAction(a, alarm)
            CardActions(actions)
            EventAlarmEditor(a, alarm, editing) { editing = false }
        }
    }
}

/** Ending a repeat asks first. Null while there is nothing to end. */
@Composable
private fun endRepeat(a: MainActivity, alarm: Alarm, now: Long): CardAction? {
    if (!alarm.canStopSeriesEarly(now)) return null
    var confirm by rememberSaveable(alarm.id) { mutableStateOf(false) }
    val label = tr("Stop repeating", "Detener repetición")
    if (confirm)
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("$label?") },
            text = {
                Text(tr("All future rings will stop.", "Se cancelarán las próximas alarmas."))
            },
            confirmButton = {
                PlainButton({
                    confirm = false
                    a.engine().stopRepeating(alarm.id)
                }) {
                    Text(label)
                }
            },
            dismissButton = {
                PlainButton({ confirm = false }) { Text(tr("Cancel", "Cancelar")) }
            },
        )
    return CardAction(Artwork.END_REPEAT, tr("End repeat", "No repetir"), label) { confirm = true }
}

/** The words this alarm asks for and where they come from. */
@Composable
private fun AlarmPhrase(a: MainActivity, alarm: Alarm) {
    val view by a.engine().data.collectAsStateWithLifecycle()
    val rule = view.sources.firstOrNull { it.id == alarm.source }
    val title = alarm.smartTitle(rule)
    val premium = premiumAi(a) && title != null
    val on = newPhrases(a) && title != null
    val wanted =
        remember(title, alarm.source, view.choices) {
            val calendar = view.choices.firstOrNull { it.id == alarm.source }?.name.orEmpty()
            title?.let { Wanted(it, calendar) }
        }
    val look = lookAt(a, if (on) listOfNotNull(wanted) else emptyList())
    val pool = aiPhrases(a, alarm, rule)
    val tone = aiTone(a)
    val next = pool?.next(tone)
    val last = pool?.used?.lastOrNull()
    val writing = on && next == null && look.writing
    val name =
        when {
            premium && !on -> tr("AI phrasing · off", "Frases con IA · desactivadas")
            rule != null -> rule.phraseStyle.label(premium)
            alarm.manual -> alarm.phraseMode.label(premium)
            else -> tr("Typing challenge", "Reto de escritura")
        }
    val note =
        when {
            !on -> null
            last != null -> tr("Last time: “$last”", "La última vez: «$last»")
            next != null -> tr("A new one every time it rings.", "Una nueva cada vez que suena.")
            writing -> null
            look.issue.isNotEmpty() -> aiIssue(look.issue)
            else -> wanted?.let(::ownPhraseNote)
        }
    Surface(color = colors.secondaryContainer, shape = Shell) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            NoteLine(
                when {
                    rule != null -> rule.phraseStyle.art(premium)
                    alarm.manual -> alarm.phraseMode.art(premium)
                    else -> Artwork.WRITE
                },
                name,
                colors.onSecondaryContainer,
            )
            Text(
                if (writing) tr("Writing…", "Escribiendo…") else next ?: alarm.phrase,
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = type.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            if (note != null) Text(note, style = type.bodyMedium)
        }
    }
    if (rule?.phraseStyle == PhraseStyle.CALENDAR) UseEventTitles(a.engine(), rule, alarm.title)
    val shown = listOfNotNull(next, last)
    if (shown.isNotEmpty()) AiReport(a, "phrase", shown.joinToString("\n"))
}

/** Tap to see the rule behind the ring time. */
@Composable
private fun WhyThisTime(a: MainActivity, alarm: Alarm) {
    var why by rememberSaveable(alarm.id) { mutableStateOf(false) }
    Column {
        IdeaRow(tr("Why this time?", "¿Por qué a esta hora?"), Artwork.WHY) { why = !why }
        AnimatedVisibility(why) {
            Box(Modifier.padding(horizontal = 4.dp, vertical = 10.dp)) { TimeReason(a, alarm) }
        }
    }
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
                        "Rings on this phone · $at. The group time is $event.",
                        "Suena en este teléfono · $at. La hora del grupo es $event.",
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
                        "Tu regla programa la alarma $advance antes de la cita de ${las(event)}.",
                    )
                else ->
                    tr(
                        "This calendar rings at the event start, $event.",
                        "Este calendario suena al comenzar la cita, $event.",
                    )
            }
        Hint(whyText)
        if (alarm.manual || alarm.shared) return@Column
        if (alarm.repeats)
            Hint(
                tr(
                    "It repeats only in Alarmoment. Your calendar doesn’t change.",
                    "Se repite solo en Alarmoment. Tu calendario no cambia.",
                ),
            )
        if (alarm.state == State.ARMED) {
            val view by a.engine().data.collectAsStateWithLifecycle()
            CalendarReceipt(a, alarm, view)
            Hint(
                tr("Last updated from your calendar · ", "Última actualización desde tu calendario · ") +
                    a.stamp(alarm.detected.wholeMinute()),
            )
        }
    }
}
