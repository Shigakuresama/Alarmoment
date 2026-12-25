package app.bridgealarm

import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal const val HIDDEN_CALENDARS = "display.hiddenCalendars"

@Composable
internal fun AddCalendarAccount(a: MainActivity) {
    SoftButton({ a.settings(Settings.ACTION_ADD_ACCOUNT) }, Modifier.fillMaxWidth()) {
        Illustration(Artwork.PEOPLE, Modifier.size(26.dp))
        Spacer(Modifier.width(8.dp))
        Text(tr("Add an account in Android", "Añadir una cuenta en Android"))
    }
}

/** A projection for the Calendars tab only. Never pass it to the engine or the alarm dashboard. */
internal fun ViewData.calendarDisplay(hidden: Set<String>): ViewData {
    if (hidden.isEmpty()) return this
    return copy(
        choices = choices.filterNot { it.id in hidden },
        alarms = alarms.filterNot { it.source in hidden },
        sources = sources.filterNot { it.id in hidden },
    )
}

@Composable
internal fun CalendarVisibility(
    a: MainActivity,
    view: ViewData,
    hidden: Set<String>,
    update: (Set<String>) -> Unit,
) {
    val count = view.choices.count { it.id in hidden }
    var show by rememberSaveable { mutableStateOf(false) }
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        val connected = view.sources.size
        Text(
            tr("Connected · $connected", "Conectados · $connected"),
            Modifier.padding(end = 10.dp),
            style = type.labelLarge,
            color = colors.onSurfaceVariant,
        )
        SoftButton({ show = true }) {
            Illustration(Artwork.CALENDAR, Modifier.size(26.dp))
            Spacer(Modifier.width(7.dp))
            Text(
                if (count == 0) tr("Manage calendars", "Ver calendarios")
                else tr("Hidden · $count", "Ocultos · $count"),
            )
        }
    }
    if (!show) return
    val connected = view.sources.mapTo(hashSetOf()) { it.id }
    AlertDialog(
        onDismissRequest = { show = false },
        title = { Text(tr("Show calendars", "Mostrar calendarios")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Hint(
                    tr(
                        "Hide a calendar from this list and Agenda. Its alarms still ring and appear in Alarms.",
                        "Oculta un calendario en la lista y en Agenda. Sus alarmas siguen sonando y aparecen en Alarmas.",
                    ),
                )
                view.choices
                    .groupBy { it.account }
                    .forEach { (account, calendars) ->
                        Text(account, style = type.labelLarge, color = colors.primary)
                        calendars.forEach { calendar ->
                            key(calendar.id) {
                                val shown = calendar.id !in hidden
                                Row(
                                    Modifier.fillMaxWidth()
                                        .heightIn(min = 56.dp)
                                        .toggleable(shown, role = Role.Switch) {
                                            update(
                                                if (shown) hidden + calendar.id
                                                else hidden - calendar.id,
                                            )
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        WholeWords(
                                            view.labelFor(calendar).title,
                                            style = type.titleSmall,
                                        )
                                        Hint(
                                            if (!shown) tr("Hidden", "Oculto")
                                            else if (calendar.id in connected)
                                                tr("Connected", "Conectado")
                                            else tr("Visible", "Visible"),
                                        )
                                    }
                                    Switch(checked = shown, onCheckedChange = null)
                                }
                            }
                        }
                    }
                if (hidden.isNotEmpty())
                    PlainButton({ update(emptySet()) }) {
                        Text(tr("Show all", "Mostrar todos"))
                    }
                AddCalendarAccount(a)
                SoftButton(
                    { a.settings(Settings.ACTION_SYNC_SETTINGS) },
                    Modifier.fillMaxWidth(),
                ) {
                    Text(tr("Manage accounts in Android", "Gestionar cuentas en Android"))
                }
            }
        },
        confirmButton = { PlainButton({ show = false }) { Text(tr("Done", "Listo")) } },
    )
}
