package app.bridgealarm

import android.os.Build
import android.provider.Settings
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

internal data class HomeSchedule(
    val next: Alarm?,
    val attention: List<Alarm>,
    val later: List<Alarm>,
    val summary: List<Alarm>,
) {
    val hiddenDates
        get() = later.size - summary.size

    val empty
        get() = next == null && attention.isEmpty() && later.isEmpty()
}

internal fun homeSchedule(rows: List<Alarm>): HomeSchedule {
    // A pending wake-up check has its own card with I'm up. It is not a separate alarm.
    val upcoming = rows.filterNot { it.awakeRecheck }.comingUp()
    val pending = upcoming.takeWhile { it.state != State.ARMED }
    val confirmed = upcoming.drop(pending.size)
    // Collapse a repeat before removing the featured occurrence. Otherwise tomorrow's
    // repeat would immediately replace it and look like a second alarm.
    return HomeSchedule(
        confirmed.firstOrNull(),
        pending,
        confirmed.drop(1),
        confirmed.nextPerSeries().drop(1),
    )
}

@Composable
internal fun Attention(
    a: MainActivity,
    rows: List<Alarm>,
    device: DeviceStatus,
    show: () -> Unit,
) {
    val first = rows.first()
    val permission = !device.exact && Build.VERSION.SDK_INT >= 31
    val quietHeld = first.state == State.QUEUED && first.suppressed(a.engine().options.hourlyWindow())
    val queued = first.state == State.QUEUED && !quietHeld
    Surface(color = colors.tertiaryContainer, shape = Shell) {
        Column(
            Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                tr("Not scheduled", "Sin programar"),
                style = type.titleMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            Text(
                a.stamp(first.fire) + " · " + first.title,
                style = type.bodyLarge,
            )
            Text(
                when {
                    permission ->
                        tr(
                            "Android needs exact alarm access.",
                            "Android necesita permiso para alarmas exactas.",
                        )
                    quietHeld ->
                        tr(
                            "Held by quiet hours.",
                            "En pausa por horas de silencio.",
                        )
                    queued ->
                        tr(
                            "This phone schedules $MAX_PHONE_ALARMS alarms at a time. This one follows as earlier ones finish.",
                            "Este teléfono programa $MAX_PHONE_ALARMS alarmas a la vez. Esta seguirá cuando terminen las anteriores.",
                        )
                    first.state == State.ERROR ->
                        tr(
                            "Android could not schedule this alarm.",
                            "Android no pudo programar esta alarma.",
                        )
                    else ->
                        tr(
                            "Waiting for Android to confirm.",
                            "Esperando la confirmación de Android.",
                        )
                },
                style = type.bodyMedium,
            )
            FlowRow {
                PlainButton({
                    if (permission) a.settings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                    else a.engine().refresh()
                }) {
                    Text(
                        if (permission) tr("Review permission", "Revisar permiso")
                        else tr("Check again", "Revisar de nuevo"),
                    )
                }
                PlainButton(show) {
                    Text(tr("View pending", "Ver pendientes") + " · " + rows.size)
                }
            }
        }
    }
}

/** How much of a photo stays clear under the words. */
private val PICTURE = 92.dp

@Composable
internal fun Hero(
    a: MainActivity,
    view: ViewData,
    next: Alarm?,
    source: String?,
    openSource: (() -> Unit)?,
    edit: (Alarm?) -> Unit,
    rehearse: (String) -> Unit,
    wide: Boolean = false,
    mascot: ((Long) -> Mascot?)? = null,
) {
    var expand by rememberSaveable(next?.id) { mutableStateOf(false) }
    val hasActions = next != null && !next.shared && !next.soundTest
    val face: @Composable () -> Unit = {
        // One "now" for both the countdown line and the greeting, so they always agree.
        val now =
            remember(next?.id, next?.fire, a.wallTime, homeClockOverride) {
                homeClockOverride ?: System.currentTimeMillis()
            }
        val greeting = mascot?.invoke(now)
        val scene = a.engine().options.scene(next?.takeUnless { it.soundTest }, view)
        val open =
            Modifier.clickable(enabled = next?.soundTest != true) {
                    if (next == null) edit(null) else expand = !expand
                }
                .semantics {
                    if (next != null && !next.soundTest)
                        stateDescription =
                            if (expand) tr("Expanded", "Abierta") else tr("Collapsed", "Cerrada")
                }
        SceneCard(scene, RoundedCornerShape(30.dp), open, picture = PICTURE) { ink ->
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 20.dp, top = 21.dp)) {
                    // A one-line greeting inside the hero, not another card above the list.
                    if (greeting != null) {
                        Row(
                            Modifier.padding(bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            // Decorative: Illustration draws without semantics, the text is read.
                            Illustration(greeting.mood.art, Modifier.size(40.dp))
                            WholeWords(
                                greeting.text,
                                Modifier.weight(1f),
                                color = ink.text,
                                style = type.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Illustration(
                            if (next == null) Artwork.CLOCK else Artwork.DONE,
                            Modifier.size(24.dp),
                        )
                        WholeWords(
                            if (next == null) tr("Your schedule", "Tu horario")
                            else tr("Scheduled on this phone", "Programada en este teléfono"),
                            Modifier.weight(1f),
                            color = ink.label,
                            style = type.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (next != null && !next.soundTest) {
                            val rule = view.sources.firstOrNull { it.id == next.source }
                            ChallengeMark(next, aiPhrasing(a, next, rule), 40.dp)
                            Icon(
                                if (expand) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                tr("Alarm options", "Opciones de alarma"),
                                tint = ink.soft,
                            )
                        }
                    }
                    Spacer(Modifier.height(9.dp))
                    if (next == null) {
                        Text(
                            tr("No alarm scheduled", "Sin alarmas programadas"),
                            style = type.headlineMedium.copy(letterSpacing = (-.035).em),
                            fontWeight = FontWeight.SemiBold,
                            color = ink.text,
                        )
                    } else {
                        AnimatedContent(
                            next.fire,
                            transitionSpec = {
                                (fadeIn(tween(220)) +
                                    slideInVertically(tween(240)) { it / 6 }) togetherWith
                                    fadeOut(tween(90))
                            },
                            label = "Confirmed time",
                        ) { fire ->
                            AlarmTime(
                                a.time(fire),
                                64,
                                weight = FontWeight.SemiBold,
                                align = androidx.compose.ui.text.style.TextAlign.Start,
                                color = ink.text,
                            )
                        }
                        Text(
                            day(next.fire) + " · " + next.title,
                            style = type.titleMedium,
                            color = ink.text,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (next.leadSeconds > 0 && next.snoozes == 0) next.leadSummary(a)
                            else
                                (if (next.snoozes > 0) tr("Snoozed", "Pospuesta")
                                else next.challengeLabel()) +
                                    source?.let { " · $it" }.orEmpty() +
                                    " · " +
                                    remainingText(next.fire, now),
                            color = ink.soft,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = type.bodyMedium,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }
                when (scene.face) {
                    AlarmFace.HORIZON -> Dawn()
                    AlarmFace.CLASSIC -> Spacer(Modifier.height(22.dp))
                    AlarmFace.MIDNIGHT ->
                        Constellation(Modifier.fillMaxWidth().padding(top = 6.dp).height(84.dp))
                    AlarmFace.FOCUS ->
                        DialScale(
                            ink.text,
                            Modifier.fillMaxWidth()
                                .padding(start = 28.dp, end = 28.dp, top = 20.dp, bottom = 16.dp)
                                .height(19.dp),
                        )
                    else -> Spacer(Modifier.height(PICTURE))
                }
            }
        }
    }
    val controls: @Composable () -> Unit = {
        if (next != null) {
            AnimatedContent(
                expand,
                transitionSpec = { fadeIn(tween(175, 50)) togetherWith fadeOut(tween(100)) },
                label = "Alarm actions",
            ) { expanded ->
                if (expanded)
                    Panel {
                        Text(next.title, style = type.titleMedium)
                        AlarmFacts(next.facts(a::time))
                        EditGraceNote(a, next)
                        PausedNote(a, next)
                        Options(a, next, edit, rehearse)
                    }
                else if (hasActions) {
                    NextActions(a, next, source, openSource, { edit(next) }, { rehearse(next.id) })
                }
            }
        }
    }
    if (wide && hasActions)
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Box(Modifier.weight(1f)) { face() }
            Box(Modifier.weight(1f)) { controls() }
        }
    else
        Column {
            face()
            if (hasActions) Spacer(Modifier.height(12.dp))
            controls()
        }
}

/** One quiet reveal, never a continuous animation. Compose respects the device motion scale. */
@Composable
private fun Dawn() {
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, tween(710, easing = LinearOutSlowInEasing)) }
    Box(Modifier.fillMaxWidth().clipToBounds()) {
        Landscape(
            Modifier.fillMaxWidth().graphicsLayer {
                compositingStrategy = CompositingStrategy.ModulateAlpha
                translationY = (1f - rise.value) * size.height * .085f
                alpha = .68f + .32f * rise.value
            },
        )
    }
}

@Composable
internal fun FirstAlarm(add: () -> Unit, calendar: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Action(tr("Set a personal alarm", "Crear alarma personal"), Artwork.CLOCK, add)
        SoftButton(
            calendar,
            Modifier.fillMaxWidth().heightIn(min = 54.dp),
        ) {
            Illustration(Artwork.CALENDAR, Modifier.size(28.dp))
            Spacer(Modifier.width(8.dp))
            Text(tr("Use my calendar", "Usar mi calendario"), style = type.titleMedium)
        }
    }
}

@Composable
internal fun CalendarReceipt(a: MainActivity, row: Alarm, view: ViewData) {
    val source = view.sources.find { it.id == row.source } ?: return
    val calendar = view.choices.find { it.id == row.source }
    val report = view.reports[row.source]
    val event = report?.upcoming?.find { it.eventKey() == row.eventKey() && it.start == row.start }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (event != null && calendar != null) {
            CheckLine(tr("Event found in ", "Evento en ") + calendar.name, true)
            CheckLine(
                ruleResult(source, event, row),
                row.custom || source.acceptsTitle(event.title),
            )
        } else {
            CheckLine(
                tr(
                    "Last saved event · Check calendar sync",
                    "Última cita guardada · Revisa la sincronización",
                ),
                false,
            )
        }
        CheckLine(
            row.challengeLabel() +
                a.time(row.fire).let { tr(" alarm set for $it", " · alarma a ${las(it)}") },
            row.state == State.ARMED,
        )
    }
}

@Composable
internal fun CheckLine(label: String, okay: Boolean) {
    val state = if (okay) tr("Confirmed", "Confirmado") else tr("Check", "Revisar")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Illustration(
            if (okay) Artwork.DONE else Artwork.QUESTION,
            Modifier.size(24.dp).semantics { contentDescription = state },
        )
        Text(label, style = type.bodyMedium, color = colors.onSurface)
    }
}

internal fun ruleResult(source: Source, event: Occurrence, row: Alarm?): String {
    val prefix =
        source.prefix
            ?: PrefixRule.defaults.firstOrNull { PrefixRule.matches(event.title, it) }
            ?: "Alarmoment"
    return when {
        row?.custom == true && row.active ->
            tr("Included for this event only", "Incluido solo para esta cita")
        source.mode == Mode.SELECT ->
            tr("Pick events · Choose this event", "Selección manual · Elige esta cita")
        source.mode == Mode.TIMED && event.allDay -> tr("All-day event", "Evento de todo el día")
        source.mode == Mode.TIMED -> tr("All timed events", "Todos los eventos con hora")
        source.acceptsTitle(event.title) ->
            tr("Title starts with “$prefix”", "El título empieza por «$prefix»")
        else -> tr("Title needs “$prefix”", "Falta «$prefix» en el título")
    }
}
