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
    item(key = "calendar-heading") { CalendarHeading(agenda, select) }
    if (agenda) {
        calendarAgenda(a, v, browse)
        return
    }
    if (!device.calendar) {
        item {
            Panel {
                Info(
                    Icons.Outlined.CalendarMonth,
                    tr("Connect a calendar", "Conectar un calendario"),
                    calendarDisclosure,
                )
                val access = SetupStep.CALENDAR.access(device)
                Action(access.action) { access.request(a) }
            }
        }
        if (v.categories.isNotEmpty()) groupedCalendars(a, v.copy(choices = emptyList()), browse)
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
        if (v.sources.isEmpty() && v.choices.any { it.sync })
            item {
                Heading(
                    tr("Connect a calendar", "Conectar un calendario"),
                    tr(
                        "Choose a calendar below. Preview your alarm times before saving.",
                        "Elige un calendario para ver a qué hora sonarán las alarmas antes de guardar.",
                    ),
                )
            }
        if (v.sources.isNotEmpty())
            item(key = "calendar-check") { CalendarCheck(a, v, device.exact) }
        groupedCalendars(a, v, browse)
        item(key = "calendar-category") { AddCategory(a, v) }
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

internal fun LazyListScope.challenges(a: MainActivity, practice: (Task) -> Unit) {
    val e = a.engine()
    item {
        Panel {
            Info(
                Icons.Outlined.Extension,
                tr("Silent practice", "Práctica en silencio"),
                tr(
                    "Try the default challenge without scheduling an alarm.",
                    "Prueba el reto predeterminado sin programar una alarma.",
                ),
            )
            Action(tr("Practice silently", "Practicar en silencio")) { practice(e.defaultTask) }
        }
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
    item { StorePanel(a) }
}

@Composable
internal fun Privacy(a: MainActivity, terms: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    val title =
        if (terms) tr("Group terms", "Condiciones de los grupos")
        else tr("Privacy policy", "Política de privacidad")
    TextButton({ open = true }, Modifier.fillMaxWidth()) { Text(title) }
    if (open) {
        val policy =
            remember(terms) {
                val doc = if (terms) "terms" else "privacy"
                a.assets.open(doc + tr("-en.txt", "-es.txt")).bufferedReader().use {
                    it.readText()
                }
            }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(policy)
                    if (BuildConfig.SUPPORT_EMAIL.isNotBlank()) {
                        Text(tr("Contact", "Contacto"), style = type.titleMedium)
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(BuildConfig.SUPPORT_EMAIL)
                        }
                    } else {
                        Hint(
                            tr(
                                "Preview copy · Public contact pending",
                                "Borrador · Contacto público pendiente",
                            ),
                        )
                    }
                }
            },
            confirmButton = { TextButton({ open = false }) { Text(tr("Close", "Cerrar")) } },
        )
    }
}
