package app.bridgealarm

import android.provider.Settings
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
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle

fun LazyListScope.calendars(
    a: MainActivity,
    v: ViewData,
    device: DeviceStatus,
    browse: (String) -> Unit,
    agenda: Boolean,
    select: (Boolean) -> Unit,
) {
    val e = a.engine()
    item(key = "calendar-heading") { CalendarHeading(a, v, agenda, select) }
    if (agenda) {
        calendarAgenda(a, v, browse)
        return
    }
    if (!device.calendar) {
        if (v.categories.isNotEmpty()) groupedCalendars(a, v.copy(choices = emptyList()), browse)
        item { Requirements(a, device) }
    } else if (!v.calendarReady)
        item {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Hint(tr("Checking calendars on this phone…", "Revisando los calendarios del teléfono…"))
        }
    else {
        if (v.error.isNotBlank()) item { Text(v.error, color = colors.error) }
        if (v.choices.none { it.sync })
            item {
                Panel {
                    Info(
                        Icons.Outlined.Sync,
                        tr("Waiting for Google Calendar", "Esperando Google Calendar"),
                        tr(
                            "Sign in on this device. Turn on sync for your Google calendar.",
                            "Inicia sesión en este dispositivo. Activa la sincronización de tu calendario de Google.",
                        ),
                    )
                    Action(tr("Account settings", "Cuentas")) {
                        a.settings(Settings.ACTION_SYNC_SETTINGS)
                    }
                }
            }
        if (v.automaticSync == false) item { SyncPaused(a) }
        groupedCalendars(a, v, browse)
        if (v.sources.isNotEmpty())
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CheckCalendars(a)
                    BatteryLink(a, device.background)
                }
            }

        items(v.sources.filter { s -> v.choices.none { it.id == s.id } }) { s ->
            var remove by remember { mutableStateOf(false) }
            if (remove) ConfirmDisconnect(s, e) { remove = false }
            TextButton({ remove = true }) {
                Text(tr("Disconnect unavailable calendar", "Desconectar calendario no disponible"))
            }
        }
    }
    item {
        val example = voiceExample(v.choices, v.sources)
        Panel {
            Info(
                Icons.Outlined.MicNone,
                tr("Say it to Gemini", "Díselo a Gemini"),
                example.example,
                true,
            )
            Hint(example.note)
        }
    }
}

@Composable
fun ConfirmDisconnect(s: Source, e: Engine, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr("Disconnect calendar?", "¿Desconectar calendario?")) },
        text = {
            Text(
                tr(
                    "Removes its upcoming alarms from this phone. Events stay in Google Calendar.",
                    "Quita sus alarmas futuras del teléfono. Los eventos siguen en Google Calendar.",
                ),
            )
        },
        confirmButton = {
            TextButton({
                e.disconnect(s)
                close()
            }) {
                Text(tr("Disconnect", "Desconectar"))
            }
        },
        dismissButton = { TextButton(close) { Text(tr("Cancel", "Cancelar")) } },
    )
}

fun LazyListScope.challenges(a: MainActivity, practice: (Task) -> Unit) {
    val e = a.engine()
    item {
        Heading(
            tr("Challenges", "Retos"),
            tr(
                "Try each one. Solve it to silence a real alarm.",
                "Prueba cada uno. Resuélvelo para silenciar una alarma real.",
            ),
        )
    }
    item {
        SoundPanel(a)
    }
    item {
        val snapshot by e.data.collectAsStateWithLifecycle()
        var trying by rememberSaveable { mutableStateOf<String?>(null) }
        trying?.let { phrase -> ChallengePreview(a, phrase) { trying = null } }
        val phrases =
            snapshot.choices.mapNotNull { calendar ->
                snapshot.sources
                    .find { it.id == calendar.id && it.task in listOf(Task.PHRASE, Task.RANDOM) }
                    ?.let { source ->
                        val example =
                            snapshot.alarms.firstOrNull {
                                it.active && it.source == source.id && it.challenge() == Task.PHRASE
                            }
                        if (source.phraseStyle == PhraseStyle.SMART)
                            example?.let {
                                (calendar.name + " · " + source.phraseStyle.label()) to it.phrase
                            }
                        else calendar.name to CalendarPhrases.text(source, calendar.name)
                    }
            }
        if (phrases.isNotEmpty())
            Panel {
                Text(tr("Calendar phrases", "Frases por calendario"), style = type.titleMedium)
                phrases.forEach { (name, phrase) ->
                    HorizontalDivider()
                    Text(name, style = type.labelLarge, color = colors.primary)
                    Text(phrase, style = type.bodyLarge)
                    OutlinedButton({ trying = phrase }, Modifier.fillMaxWidth()) {
                        Text(tr("Try this phrase", "Probar esta frase"))
                    }
                }
            }
    }
    item {
        val access by e.access.collectAsStateWithLifecycle()
        var default by remember(access) { mutableStateOf(e.defaultTask) }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            availableTasks(access).forEach { task ->
                Panel {
                    Info(
                        when (task) {
                            Task.PHRASE -> Icons.Outlined.Keyboard
                            Task.CODE -> Icons.Outlined.Password
                            Task.MATH -> Icons.Outlined.Calculate
                            Task.RANDOM -> Icons.Outlined.Shuffle
                            Task.COMBO -> Icons.Outlined.Layers
                        },
                        task.label(),
                        when (task) {
                            Task.PHRASE -> tr("Manual alarms · ", "Alarmas manuales · ") + e.phrase
                            Task.CODE -> tr("Six random characters", "Seis caracteres aleatorios")
                            Task.MATH -> tr("Add two numbers", "Suma dos números")
                            Task.RANDOM ->
                                tr(
                                    "Phrase, code or math, chosen for each alarm",
                                    "Frase, código o cálculo para cada alarma",
                                )
                            Task.COMBO ->
                                tr(
                                    "Copy a code, then solve a sum",
                                    "Copia un código y resuelve una suma",
                                )
                        },
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            { practice(task) },
                            Modifier.semantics {
                                contentDescription = tr("Practice ", "Practicar ") + task.label()
                            },
                        ) {
                            Text(tr("Practice", "Practicar"))
                        }
                        if (task != default)
                            TextButton({
                                default = task
                                e.prefs.edit { putString("task", task.name) }
                            }) {
                                Text(tr("Make default", "Predeterminar"))
                            }
                        else
                            Text(
                                tr("Default", "Predeterminado"),
                                Modifier.padding(12.dp),
                                color = colors.primary,
                            )
                    }
                }
            }
            Hint(
                tr(
                    "Defaults apply to new alarms and new calendar connections.",
                    "El valor predeterminado se aplica a nuevas alarmas y conexiones.",
                ),
            )
        }
    }
}

fun LazyListScope.preferences(
    a: MainActivity,
    v: ViewData,
    device: DeviceStatus,
    calendars: () -> Unit,
) {
    item { Heading(tr("Settings", "Ajustes")) }
    item { BubbleSettings(a) }
    item { Requirements(a, device) }
    item {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            WakeSettings(a, v, device, calendars)
        }
    }
    item { Readiness(a, device) }
    item { StorePanel(a) }
    item {
        Panel {
            Info(
                Icons.Outlined.Security,
                tr("Alarm readiness", "Estado de alarma"),
                tr(
                    "Keep notifications, exact alarms and full-screen access on. Check alarm volume and Do Not Disturb.",
                    "Activa notificaciones, alarmas exactas y pantalla completa. Revisa volumen y No molestar.",
                ),
            )
            OutlinedButton(
                { a.settings(Settings.ACTION_SOUND_SETTINGS) },
                Modifier.fillMaxWidth(),
            ) {
                Text(tr("Sound settings", "Ajustes de sonido"))
            }
            Hint(
                tr(
                    "A powered-off phone or force-stopped app cannot ring. Reopen after force-stop. On Galaxy, keep Bridge Alarm and Calendar out of deep sleep.",
                    "No sonará si apagas el teléfono o fuerzas la detención. Vuelve a abrir la app. En Galaxy evita la suspensión profunda de ambas apps.",
                ),
            )
        }
    }
    item {
        Panel {
            Info(
                Icons.Outlined.Sync,
                tr("On this phone", "En este teléfono"),
                tr(
                    "Calendar changes can take time. Repeating events are expanded 45 days ahead. Only “Scheduled” means Android accepted the alarm.",
                    "Puede haber retrasos. Las repeticiones se calculan con 45 días de anticipación. Solo «Programada» indica que Android aceptó la alarma.",
                ),
            )
            Hint(
                tr(
                    "Bridge reads calendars without editing them. Manage shared calendars separately in Groups. Clearing this phone does not delete your account.",
                    "Bridge lee los calendarios sin modificarlos. Gestiona los calendarios compartidos en Grupos. Borrar los datos locales no elimina tu cuenta.",
                ),
            )
            Hint("Bridge Alarm · " + BuildConfig.VERSION_NAME)
        }
    }
    item { Privacy(a) }
    if (!BuildConfig.PRO_PREVIEW) item { TestBanner(a) }
}

@Composable
private fun Privacy(a: MainActivity) {
    var open by remember { mutableStateOf(false) }
    val title = tr("Privacy policy", "Política de privacidad")
    TextButton({ open = true }, Modifier.fillMaxWidth()) { Text(title) }
    if (open) {
        val policy = remember {
            a.assets.open(tr("privacy-en.txt", "privacy-es.txt")).bufferedReader().use {
                it.readText()
            }
        }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(title) },
            text = {
                Text(policy, Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = { TextButton({ open = false }) { Text(tr("Close", "Cerrar")) } },
        )
    }
}
