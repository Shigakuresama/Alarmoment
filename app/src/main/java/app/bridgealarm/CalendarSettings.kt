package app.bridgealarm

import android.provider.Settings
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
    var practicing by rememberSaveable(c.id) { mutableStateOf<String?>(null) }
    practicing?.let { phrase -> ChallengePreview(a, phrase) { practicing = null } }
    val current = v.sources.find { it.id == c.id }
    val access by e.access.collectAsStateWithLifecycle()
    val connected = current != null
    val canAdd = Policy.canAdd(access, v.sources.size)
    var expanded by
        rememberSaveable(c.id) {
            mutableStateOf(!connected && c.name.equals("Alarmas Reto", true) && v.sources.isEmpty())
        }
    var mode by rememberSaveable(current) { mutableStateOf(current?.mode ?: c.suggestedMode()) }
    var prefix by rememberSaveable(current) { mutableStateOf(current?.prefix) }
    var review by rememberSaveable(current) { mutableStateOf(false) }
    var lead by rememberSaveable(current) { mutableIntStateOf(current?.lead ?: 0) }
    var task by rememberSaveable(current) { mutableStateOf(current?.task ?: e.defaultTask) }
    var style by
        rememberSaveable(current) { mutableStateOf(current?.phraseStyle ?: PhraseStyle.CALENDAR) }
    var custom by rememberSaveable(current) { mutableStateOf(current?.customPhrase.orEmpty()) }
    var remove by remember { mutableStateOf(false) }
    var confirmPrimary by rememberSaveable(c.id) { mutableStateOf(false) }
    if (remove && current != null) ConfirmDisconnect(current, e) { remove = false }
    var sound by rememberSaveable(current) { mutableStateOf(current?.sound.orEmpty()) }
    val updated =
        Source(
            c.id,
            mode,
            lead,
            task,
            style,
            custom.trim(),
            sound,
            prefix
                ?.takeIf { mode == Mode.PREFIX || PrefixRule.valid(it) }
                ?.let(PrefixRule::normalize) ?: if (mode != Mode.PREFIX) current?.prefix else null,
        )
    // Only read a disconnected calendar after its owner opens this specific rule.
    val initial by
        produceState<CalendarReport?>(null, c, expanded, connected, mode, canAdd) {
            value = null
            if (expanded && !connected && canAdd && c.sync && mode == Mode.PREFIX) {
                value =
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        val now = System.currentTimeMillis()
                        try {
                            CalendarReport.from(
                                CalendarFeed(a.contentResolver).read(c, now, emptyList()),
                                now,
                            )
                        } catch (_: RuntimeException) {
                            null
                        }
                    }
            }
        }
    val report = v.reports[c.id] ?: initial
    val impact =
        remember(updated, report, v.alarms) {
            report
                ?.takeUnless { it.reduced || it.seriesUnavailable }
                ?.let { ruleImpact(updated, it, v.alarms, System.currentTimeMillis()) }
        }
    val smartAllowed = Policy.canUsePhrase(access, PhraseStyle.SMART, current)
    val invalid =
        (mode == Mode.PREFIX && !PrefixRule.valid(prefix)) ||
            (style == PhraseStyle.CUSTOM && updated.customPhrase.isBlank()) ||
            (style == PhraseStyle.SMART && !smartAllowed)
    fun save() {
        review = false
        e.connect(updated)
        expanded = false
        confirmPrimary = false
    }
    val filterChanged =
        current?.mode != updated.mode ||
            (updated.mode == Mode.PREFIX && current.prefix != updated.prefix)
    if (review)
        ReviewCalendarRule(a, c.name, updated, impact, filterChanged, { review = false }, ::save)
    if (confirmPrimary)
        AlertDialog(
            onDismissRequest = { confirmPrimary = false },
            title = { Text(tr("Alarm for every appointment?", "¿Alarma para cada cita?")) },
            text = {
                Text(
                    tr(
                        "This is your primary calendar. Every timed event will create an alarm. Choose Prefix to limit this to named alarms.",
                        "Este es tu calendario principal. Cada cita con hora activará una alarma. Para limitarlo a alarmas, elige Prefijo.",
                    ),
                )
            },
            confirmButton = {
                TextButton({
                    confirmPrimary = false
                    if (current?.mode == Mode.PREFIX) review = true else save()
                }) {
                    Text(tr("Use all timed events", "Usar todas las citas"))
                }
            },
            dismissButton = {
                TextButton({ confirmPrimary = false }) { Text(tr("Go back", "Volver")) }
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
            Info(
                if (connected) Icons.Outlined.CheckCircle else Icons.Outlined.CalendarMonth,
                c.name,
                c.account +
                    "\n" +
                    when {
                        !c.sync ->
                            tr(
                                "Sync off or calendar unavailable",
                                "Sin sincronización o no disponible",
                            )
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
                    if (current.lead > 0)
                        tr("${current.lead} min early", "${current.lead} min antes")
                    else tr("At event time", "A la hora de la cita")
                val rule =
                    if (current.task == Task.PHRASE && current.phraseStyle == PhraseStyle.SMART)
                        tr("Smart text", "Texto inteligente")
                    else current.task.label()
                Hint(rule + " · " + offset)
            }
            OutlinedButton({ browse(c.id) }, Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.DateRange, null)
                Spacer(Modifier.width(8.dp))
                Text(tr("View events", "Ver eventos"))
            }
            if (!expanded)
                TextButton({ expanded = true }, Modifier.fillMaxWidth()) {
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
                    OutlinedButton({ a.settings(Settings.ACTION_SYNC_SETTINGS) }) {
                        Text(tr("Sync settings", "Sincronización"))
                    }
                } else if (!connected && !canAdd) {
                    Hint(
                        tr(
                            "These events won’t appear in Coming up yet. Free connects one calendar. Switch calendars or use Pro to keep both.",
                            "Estas citas aún no aparecen en Próximas. Free conecta un calendario. Puedes cambiarlo o usar Pro para mantener ambos.",
                        ),
                    )
                    if (BuildConfig.PRO_PREVIEW) {
                        Action(
                            tr("Try Pro · no charge", "Probar Pro · sin coste"),
                            Icons.Outlined.StarOutline,
                        ) {
                            e.preview(true)
                        }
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
                    Text(tr("Minutes before", "Minutos antes"), fontWeight = FontWeight.Medium)
                    Choices(listOf(0, 5, 10, 15, 30, 60), lead, { it.toString() }) { lead = it }
                    if (lead > 0)
                        Hint(
                            tr(
                                "If an event arrives too late for advance notice, the alarm will ring at its start.",
                                "Si ya pasó el aviso anticipado, la alarma sonará al empezar el evento.",
                            ),
                        )
                    Text(
                        tr("Challenge for this calendar", "Reto del calendario"),
                        fontWeight = FontWeight.Medium,
                    )
                    Choices(availableTasks(access), task, { it.label() }) { task = it }
                    AnimatedVisibility(task == Task.PHRASE || task == Task.RANDOM) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                tr("Phrase on the lock screen", "Frase en pantalla bloqueada"),
                                fontWeight = FontWeight.Medium,
                            )
                            val customAllowed = Policy.allows(access, Feature.PROFILE)
                            Choices(
                                PhraseStyle.entries.filter {
                                    it != PhraseStyle.CUSTOM ||
                                        customAllowed ||
                                        current?.phraseStyle == it
                                },
                                style,
                                { it.label() },
                            ) {
                                style = it
                            }
                            if (style == PhraseStyle.CUSTOM && customAllowed)
                                OutlinedTextField(
                                    custom,
                                    { custom = it.take(60) },
                                    Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    label = { Text(tr("Your phrase", "Tu frase")) },
                                )
                            if (style == PhraseStyle.SMART) {
                                SmartPreview(
                                    a,
                                    smartAllowed,
                                    v.reports[c.id]
                                        ?.upcoming
                                        ?.firstOrNull { updated.acceptsTitle(it.title) }
                                        ?.title
                                        ?.let(updated::promptTitle),
                                    CalendarPhrases.forAppointments(c.name),
                                ) {
                                    practicing = it
                                }
                            } else if (!invalid) {
                                val phrase = CalendarPhrases.text(updated, c.name)
                                Surface(shape = Shell, color = colors.secondaryContainer) {
                                    Column(
                                        Modifier.fillMaxWidth()
                                            .padding(start = 18.dp, end = 18.dp, top = 15.dp),
                                    ) {
                                        Text(
                                            phrase,
                                            color = colors.onSecondaryContainer,
                                            style = type.titleMedium,
                                        )
                                        TextButton({ practicing = phrase }) {
                                            Text(tr("Try this phrase", "Probar esta frase"))
                                        }
                                    }
                                }
                            }
                            if (style != PhraseStyle.SMART)
                                Hint(
                                    tr(
                                        "Calendar suggests a phrase from its name. Private hides the topic. Neither uses event titles.",
                                        "Calendario usa una frase basada en el nombre. Privada oculta el tema. El título de la cita no se muestra en el reto.",
                                    ),
                                )
                        }
                    }
                    SoundChoice(a, sound) { sound = it }
                    if (updated != current && !invalid)
                        Action(
                            if (connected) tr("Save rules", "Guardar reglas")
                            else tr("Connect calendar", "Conectar calendario"),
                        ) {
                            if (c.primary && mode == Mode.TIMED && current?.mode != Mode.TIMED)
                                confirmPrimary = true
                            else if (mode == Mode.PREFIX || current?.mode == Mode.PREFIX)
                                review = true
                            else save()
                        }
                }
                if (connected)
                    TextButton({ remove = true }) { Text(tr("Disconnect", "Desconectar")) }
            }
        }
    }
}
