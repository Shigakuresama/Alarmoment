package app.bridgealarm

import android.app.TimePickerDialog
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun CalendarSettings(a: MainActivity, v: ViewData, c: CalendarChoice, browse: (String) -> Unit) {
    val e = a.engine()
    val label = v.labelFor(c)
    var practicing by rememberSaveable(c.id) { mutableStateOf<String?>(null) }
    practicing?.let { phrase ->
        ChallengePreview(a, phrase, categoryId = v.category(c.id)?.id.orEmpty()) {
            practicing = null
        }
    }
    val current = v.sources.find { it.id == c.id }
    val access by e.access.collectAsStateWithLifecycle()
    val connected = current != null
    var expanded by
        rememberSaveable(c.id) {
            mutableStateOf(!connected && c.name.equals("Alarmas Reto", true) && v.sources.isEmpty())
        }
    var mode by rememberSaveable(current) { mutableStateOf(current?.mode ?: c.suggestedMode()) }
    var prefix by rememberSaveable(current) { mutableStateOf(current?.prefix) }
    var review by rememberSaveable(current) { mutableStateOf(false) }
    var leadSeconds by rememberSaveable(current) { mutableIntStateOf(current?.leadSeconds ?: 0) }
    var allDayMinutes by
        rememberSaveable(current) { mutableIntStateOf(current?.allDayMinutes ?: -1) }
    var task by rememberSaveable(current) { mutableStateOf(current?.task ?: e.defaultTask) }
    var style by
        rememberSaveable(current) {
            mutableStateOf(current?.phraseStyle ?: PhraseStyle.EVENT_TITLE)
        }
    var custom by rememberSaveable(current) { mutableStateOf(current?.customPhrase.orEmpty()) }
    var remove by remember { mutableStateOf(false) }
    var confirmPrimary by rememberSaveable(c.id) { mutableStateOf(false) }
    if (remove && current != null) ConfirmDisconnect(current, e) { remove = false }
    var sound by rememberSaveable(current) { mutableStateOf(current?.sound.orEmpty()) }
    var after by rememberSaveable(current) { mutableStateOf(current?.after.orEmpty()) }
    val updated =
        Source(
            c.id,
            mode,
            leadSeconds,
            task,
            if (task.canAskForText) style else current?.phraseStyle ?: PhraseStyle.CALENDAR,
            if (custom == current?.customPhrase) custom else TypedPhrase.text(custom),
            sound,
            prefix
                ?.takeIf { mode == Mode.PREFIX || PrefixRule.valid(it) }
                ?.let(PrefixRule::normalize) ?: if (mode != Mode.PREFIX) current?.prefix else null,
            after = after,
            allDayMinutes = allDayMinutes,
        )
    // Read a disconnected calendar only while its owner is setting up this specific rule.
    val initial by
        produceState<CalendarReport?>(null, c, expanded, connected) {
            value = null
            if (expanded && !connected && c.sync) {
                value =
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        readRuleReport(
                            PhoneFeed(a),
                            c.id,
                            emptyList(),
                            System.currentTimeMillis(),
                        )
                    }
            }
        }
    val report = if (connected) v.reports[c.id] else initial
    val impact =
        remember(updated, report, v.alarms, expanded) {
            report
                ?.takeIf { expanded && !it.reduced && !it.seriesUnavailable }
                ?.let { ruleImpact(updated, it, v.alarms, System.currentTimeMillis()) }
        }
    val smartAllowed = Policy.canUsePhrase(access, PhraseStyle.SMART, current)
    // Birthdays from contacts never leave the phone.
    val ai = premiumAi(a) && c.id != CONTACT_BIRTHDAYS
    val pickPhrasing = pickAiPhrasing(a) { style = PhraseStyle.SMART }
    val invalid =
        (mode == Mode.PREFIX && !PrefixRule.valid(prefix)) ||
            (updated.phraseStyle == PhraseStyle.CUSTOM &&
                !Policy.canConfigure(access, updated, current)) ||
            (updated.phraseStyle == PhraseStyle.SMART && !smartAllowed)
    val save: () -> Unit = {
        review = false
        e.connect(updated)
        expanded = false
        confirmPrimary = false
    }
    // A settings-only change (e.g. making the phrase private) still works offline.
    val scheduleChanges =
        current == null ||
            current.mode != updated.mode ||
            current.leadSeconds != updated.leadSeconds ||
            current.allDayMinutes != updated.allDayMinutes ||
            (updated.mode == Mode.PREFIX && updated.prefix != current.prefix)
    if (review) ReviewCalendarRule(a, c, label.full, updated, impact, { review = false }, save)
    if (confirmPrimary)
        AlertDialog(
            onDismissRequest = { confirmPrimary = false },
            title = { Text(tr("Alarm for every appointment?", "¿Alarma para cada cita?")) },
            text = {
                Text(
                    if (allDayMinutes in 0..1439)
                        tr(
                            "This is your primary calendar. Timed and all-day events will create alarms. Choose Prefix to limit them by title.",
                            "Este es tu calendario principal. Las citas con hora y los eventos de todo el día activarán alarmas. Elige Prefijo para limitarlas por título.",
                        )
                    else
                        tr(
                            "This is your primary calendar. Every timed event will create an alarm. Choose Prefix to limit this to named alarms.",
                            "Este es tu calendario principal. Cada cita con hora activará una alarma. Para limitarlo a alarmas, elige Prefijo.",
                        ),
                )
            },
            confirmButton = {
                PlainButton({
                    confirmPrimary = false
                    review = true
                }) {
                    Text(
                        if (allDayMinutes in 0..1439) tr("Use all events", "Usar todos los eventos")
                        else tr("Use all timed events", "Usar todas las citas"),
                    )
                }
            },
            dismissButton = {
                PlainButton({ confirmPrimary = false }) { Text(tr("Go back", "Volver")) }
            },
        )
    Panel {
        Box(
            Modifier.fillMaxWidth()
                .clickable { expanded = !expanded }
                .semantics {
                    stateDescription =
                        if (expanded) tr("Expanded", "Abierto") else tr("Collapsed", "Cerrado")
                },
        ) {
            CalendarHeader(
                c, connected,
                label.title,
                c.account +
                    "\n" +
                    when {
                        !c.sync ->
                            tr(
                                "Sync off or calendar unavailable",
                                "Sin sincronización o no disponible",
                            )
                        c.id == CONTACT_BIRTHDAYS && current != null ->
                            tr("Connected", "Conectado")
                        current != null ->
                            tr("Connected", "Conectado") +
                                " · " +
                                current.mode.label() +
                                if (current.mode == Mode.PREFIX) " · " + current.prefixLabel()
                                else ""
                        c.primary -> tr("Primary · Not connected", "Principal · Sin conectar")
                        else -> tr("Not connected", "Sin conectar")
                    },
                category = v.category(c.id),
            ) {
                Icon(
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    tr("Rules", "Reglas"),
                )
            }
        }
        if (current != null) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    v.calendarCount(c.id),
                    style = type.bodyMedium,
                    color = colors.primary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                val offset =
                    if (current.leadSeconds > 0) earlyLabel(current.leadSeconds)
                    else tr("At event time", "A la hora de la cita")
                val rule =
                    if (current.task.canAskForText)
                        current.task.label() + " · " + current.phraseStyle.label(ai)
                    else current.task.label()
                Hint(rule + " · " + offset)
                if (!expanded && current.allDayMinutes in 0..1439) Hint(current.allDayLabel(a))
            }
            SoftButton({ browse(c.id) }, Modifier.fillMaxWidth()) {
                Illustration(Artwork.CALENDAR, Modifier.size(26.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr("View events", "Ver eventos"))
            }
            if (!expanded)
                PlainButton({ expanded = true }, Modifier.fillMaxWidth()) {
                    Text(tr("Edit rules", "Editar reglas"))
                }
        }
        AnimatedVisibility(expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!c.sync) {
                    Hint(
                        tr(
                            "In Google Calendar settings, open this calendar and enable Sync.",
                            "En los ajustes de Google Calendar abre este calendario y activa Sincronizar.",
                        ),
                    )
                    CalendarLink(a)
                    SoftButton({ a.settings(Settings.ACTION_SYNC_SETTINGS) }) {
                        Text(tr("Sync settings", "Sincronización"))
                    }
                } else {
                    if (!c.visible)
                        Hint(
                            tr(
                                "This synced calendar is hidden in your calendar app.",
                                "La app de calendario oculta este calendario sincronizado.",
                            ),
                        )
                    Text(
                        tr("Create alarms for", "Crear alarmas para"),
                        fontWeight = FontWeight.Medium,
                    )
                    Choices(Mode.entries, mode, { it.label() }) { mode = it }
                    if (mode == Mode.PREFIX) {
                        PrefixEditor(prefix) { prefix = it }
                        impact?.let {
                            Text(
                                if (it.total == 1) tr("1 matching alarm", "1 alarma coincidente")
                                else
                                    tr(
                                        "${it.total} matching alarms",
                                        "${it.total} alarmas coincidentes",
                                    ),
                                color = colors.primary,
                                style = type.labelLarge,
                            )
                        }
                    } else
                        Hint(
                            when (mode) {
                                Mode.PREFIX -> ""
                                Mode.TIMED ->
                                    tr(
                                        "Every timed event, including appointments moved here.",
                                        "Todas las citas con hora, incluidas las que muevas aquí.",
                                    )
                                Mode.SELECT ->
                                    tr(
                                        "Choose individual appointments in View events.",
                                        "Activa las citas que quieras en Ver eventos.",
                                    )
                            },
                        )
                    Toggle(
                        tr("Ring all-day events", "Sonar en eventos de todo el día"),
                        allDayMinutes in 0..1439,
                    ) { enabled ->
                        allDayMinutes = if (enabled) 9 * 60 else -1
                    }
                    if (allDayMinutes in 0..1439) {
                        SoftButton(
                            onClick = {
                                TimePickerDialog(
                                        a,
                                        { _, hour, minute -> allDayMinutes = hour * 60 + minute },
                                        allDayMinutes / 60,
                                        allDayMinutes % 60,
                                        DateFormat.is24HourFormat(a),
                                    )
                                    .show()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(updated.allDayLabel(a))
                        }
                        Hint(
                            tr(
                                "Once on the first day, in local time. Early reminders count back from this time.",
                                "Una vez el primer día, en hora local. El aviso previo se calcula a partir de esta hora.",
                            ),
                        )
                    }
                    AdvancePicker(leadSeconds) { leadSeconds = it }
                    if (leadSeconds > 0)
                        Hint(
                            tr(
                                "If an event arrives too late for advance notice, the alarm will ring at its start.",
                                "Si ya pasó el aviso previo, la alarma sonará al empezar el evento.",
                            ),
                        )
                    Text(
                        tr("Challenge for this calendar", "Reto del calendario"),
                        fontWeight = FontWeight.Medium,
                    )
                    TaskPicker(task) { task = it }
                    AnimatedVisibility(task.canAskForText) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                tr("Phrase on the lock screen", "Frase en pantalla bloqueada"),
                                fontWeight = FontWeight.Medium,
                            )
                            val customAllowed = Policy.allows(access, Feature.PROFILE)
                            PhraseOptions(
                                phraseStyles(ai) {
                                    current?.phraseStyle == it ||
                                        (it != PhraseStyle.CUSTOM || customAllowed) &&
                                            (it != PhraseStyle.SMART ||
                                                smartAllowed ||
                                                BuildConfig.PRO_PREVIEW)
                                },
                                style,
                                { it.art(ai) },
                                { it.label(ai) },
                                { it.detail(ai) },
                                { it.premium },
                            ) {
                                if (ai && it == PhraseStyle.SMART) pickPhrasing() else style = it
                            }
                            if (style == PhraseStyle.CUSTOM && customAllowed)
                                PhraseField(custom, tr("Your phrase", "Tu frase")) { custom = it }
                            val titles =
                                remember(updated, impact, v.alarms) {
                                    exampleTitles(updated, impact, v.alarms)
                                }
                            val appointments = CalendarPhrases.forAppointments(c.name)
                            when {
                                style == PhraseStyle.SMART && ai ->
                                    CalendarAiPhrasing(
                                        a,
                                        remember(titles, c.name) { titles.map { Wanted(it, c.name) } },
                                        appointments,
                                        pickPhrasing,
                                    ) {
                                        practicing = it
                                    }
                                style == PhraseStyle.SMART ->
                                    SmartPreview(a, smartAllowed, titles.firstOrNull(), appointments) {
                                        practicing = it
                                    }
                                !invalid ->
                                    CalendarPhrasePreview(
                                        updated,
                                        c.name,
                                        nextTitle(updated, impact, v.alarms),
                                    ) {
                                        practicing = it
                                    }
                            }
                        }
                    }
                    SoundChoice(a, sound) { sound = it }
                    AfterRow(a, after, c.name) { after = it }
                    if (updated != current && !invalid)
                        Action(
                            if (connected) tr("Save rules", "Guardar reglas")
                            else tr("Connect calendar", "Conectar calendario"),
                        ) {
                            if (c.primary && mode == Mode.TIMED && current?.mode != Mode.TIMED)
                                confirmPrimary = true
                            else if (scheduleChanges) review = true else save()
                        }
                }
                if (connected)
                    PlainButton({ remove = true }) { Text(tr("Disconnect", "Desconectar")) }
            }
        }
    }
}
