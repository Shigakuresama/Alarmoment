package app.bridgealarm

import android.provider.Settings
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*

internal fun LazyListScope.calendars(
    a: MainActivity,
    v: ViewData,
    device: DeviceStatus,
    browse: (String) -> Unit,
    mode: CalendarView,
    hidden: Set<String>,
    setHidden: (Set<String>) -> Unit,
    openTips: () -> Unit,
    birthdayAlarms: () -> Unit,
    select: (CalendarView) -> Unit,
) {
    val e = a.engine()
    val visible = v.calendarDisplay(hidden)
    item(key = "calendar-heading") { CalendarHeading(a, mode, select) }
    // A category can hold personal alarms alone, so this never waits for a calendar.
    if (mode == CalendarView.CATEGORIES)
        item(key = "calendar-category") { AddCategory(a, visible) }
    when (mode) {
        CalendarView.AGENDA -> guideItem(a, agendaLesson())
        CalendarView.EVENTS -> guideItem(a, eventsLesson())
        CalendarView.CATEGORIES -> guideItem(a, Destination.CALENDARS)
    }
    if (device.calendar && v.calendarReady && v.choices.isNotEmpty()) {
        item(key = "calendar-visibility") { CalendarVisibility(a, v, hidden, setHidden) }
        if (visible.choices.isEmpty())
            item {
                Hint(
                    tr(
                        "All calendars are hidden. Use Hidden to show them again.",
                        "Todos los calendarios están ocultos. Pulsa Ocultos para mostrarlos.",
                    ),
                )
            }
    }
    if (mode == CalendarView.AGENDA) {
        calendarAgenda(a, visible, browse)
        return
    }
    // Without a readable calendar list every event alarm would look unlinked. Show the same
    // permission, progress or setup state as the other views until the list is in.
    if (mode == CalendarView.EVENTS && device.calendar && v.calendarReady && v.choices.isNotEmpty()) {
        calendarEvents(a, visible, device, browse) { select(CalendarView.CATEGORIES) }
        return
    }
    if (!device.calendar) {
        item {
            Panel {
                Info(
                    Artwork.CALENDAR,
                    tr("Connect a calendar", "Conectar un calendario"),
                    calendarDisclosure,
                )
                val access = SetupStep.CALENDAR.access(device)
                Action(access.action) { access.request(a) }
            }
        }
        // Contact birthdays work without calendar access.
        val birthdays =
            v.choices.filter { c ->
                c.id == CONTACT_BIRTHDAYS && v.sources.any { it.id == c.id }
            }
        // Hidden ones stay hidden here too, with the same way to show them again.
        if (birthdays.any { it.id in hidden })
            item(key = "calendar-visibility") {
                val only = v.sources.filter { it.id == CONTACT_BIRTHDAYS }
                CalendarVisibility(a, v.copy(choices = birthdays, sources = only), hidden, setHidden)
            }
        val shown = birthdays.filterNot { it.id in hidden }
        if (v.categories.isNotEmpty() || shown.isNotEmpty())
            groupedCalendars(a, visible.copy(choices = shown), browse)
        // Without Contacts access the birthday calendar has no row, so this is its off switch.
        v.sources
            .find { s -> s.id == CONTACT_BIRTHDAYS && v.choices.none { it.id == s.id } }
            ?.let { s ->
                item {
                    var remove by remember { mutableStateOf(false) }
                    if (remove) ConfirmDisconnect(s, e) { remove = false }
                    PlainButton({ remove = true }) {
                        Text(tr("Turn off birthday alarms", "Desactivar alarmas de cumpleaños"))
                    }
                }
            }
        item(key = "calendar-birthdays") { BirthdayButton(birthdayAlarms) }
        item(key = "calendar-tip") { CalendarTipLink(openTips) }
    } else if (!v.calendarReady) {
        item {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Hint(tr("Checking calendars on this phone…", "Revisando los calendarios del teléfono…"))
        }
        groupedCalendars(a, visible.copy(choices = emptyList()), browse)
    } else {
        if (v.error.isNotBlank()) item { Text(v.error, color = colors.error) }
        if (v.choices.none { it.sync })
            item {
                Panel {
                    Info(
                        Artwork.SEARCH,
                        tr("Find your calendars", "Busca tus calendarios"),
                        tr(
                            "Add your accounts in Android and enable sync for the calendars you want.",
                            "Añade tus cuentas en Android y activa los calendarios que quieras sincronizar.",
                        ),
                    )
                    AddCalendarAccount(a)
                    Action(tr("Account settings", "Cuentas")) {
                        a.settings(Settings.ACTION_SYNC_SETTINGS)
                    }
                }
            }
        if (v.automaticSync == false) item { SyncPaused(a) }
        if (v.sources.isEmpty() && visible.choices.any { it.sync })
            item {
                Heading(
                    tr("Connect a calendar", "Conectar un calendario"),
                    tr(
                        "Add as many calendars as you like. Open each one to review its alarms before saving.",
                        "Añade los calendarios que quieras. Abre cada uno y revisa sus alarmas antes de guardar.",
                    ),
                )
            }
        groupedCalendars(a, visible, browse)
        item(key = "calendar-birthdays") { BirthdayButton(birthdayAlarms) }
        item(key = "calendar-tip") { CalendarTipLink(openTips) }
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
            PlainButton({ remove = true }) {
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
                    "Removes its upcoming alarms from this phone. Events stay in your calendar.",
                    "Quita sus alarmas futuras del teléfono. Los eventos siguen en tu calendario.",
                ),
            )
        },
        confirmButton = {
            PlainButton({
                e.disconnect(s)
                close()
            }) {
                Text(tr("Disconnect", "Desconectar"))
            }
        },
        dismissButton = { PlainButton(close) { Text(tr("Cancel", "Cancelar")) } },
    )
}

@Composable
internal fun Privacy(
    a: MainActivity,
    terms: Boolean = false,
    link: @Composable (String, () -> Unit) -> Unit = { label, show ->
        PlainButton(show, Modifier.fillMaxWidth()) { Text(label) }
    },
) {
    var open by remember { mutableStateOf(false) }
    val title =
        if (terms) tr("Group terms", "Condiciones de los grupos")
        else tr("Privacy policy", "Política de privacidad")
    link(title) { open = true }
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
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // The same plain-text notice is bundled for offline use and rendered on the
                    // web.
                    for ((i, section) in policy.trim().split("\n\n").withIndex()) {
                        val parts = section.split('\n', limit = 2)
                        if (parts.size == 2 && i != 0)
                            Text(
                                parts.first(),
                                Modifier.semantics { heading() },
                                style = type.titleMedium,
                            )
                        Text(parts.last())
                    }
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
            confirmButton = { PlainButton({ open = false }) { Text(tr("Close", "Cerrar")) } },
        )
    }
}
