package app.bridgealarm

import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
fun WakeSettings(a: MainActivity, screen: Boolean) {
    val store = a.engine().options
    var o by remember { mutableStateOf(store.read()) }
    fun update(next: WakeOptions) {
        store.save(next)
        o = next
    }
    if (screen) {
        DisplayPanel(a, o, ::update)
        return
    }
    Panel { HourlySettings(a) }
    SoundPanel(a)
    AlarmVolume(a, o, ::update)
    AudioOutputPanel(a, o, ::update)
    Panel {
        Info(
            Icons.Outlined.Snooze,
            tr("Snooze", "Posponer"),
            tr("Ring again after", "Volver a sonar en"),
            true,
        )
        ChoiceRows(
            listOf(0, 1, 5, 10, 15, 30),
            o.minutes,
            { update(o.copy(minutes = it)) },
            preferredColumns = 3,
        ) { minutes, _ ->
            ChoiceText(if (minutes == 0) tr("Off", "No") else "$minutes min")
        }
        // Stays in place, but disabled, while snooze is off so the switches below never move.
        Hint(tr("Maximum snoozes per alarm", "Máximo de veces por alarma"))
        ChoiceRows(
            listOf(1, 2, 3, 5),
            o.limit,
            { update(o.copy(limit = it)) },
            preferredColumns = 4,
            enabled = o.minutes > 0,
        ) { limit, _ ->
            ChoiceText(limit.toString())
        }
        HorizontalDivider()
        Toggle(tr("Pause sound during challenges", "Pausar el sonido durante el reto"), o.quiet) {
            update(o.copy(quiet = it))
        }
        if (o.quiet) {
            Hint(
                tr(
                    "Sound pauses when you start answering, even if you take a break or make a mistake. It returns if you leave the challenge or turn off the screen.",
                    "El sonido se pausa al empezar a resolver el reto, aunque tardes o te equivoques. Vuelve si sales del reto o apagas la pantalla.",
                ),
            )
        }
        Toggle(tr("Vibrate", "Vibrar"), o.vibrate) { update(o.copy(vibrate = it)) }
    }
}

@Composable
internal fun TimeSettings(a: MainActivity, device: DeviceStatus) {
    Panel {
        Info(
            Icons.Outlined.Public,
            tr("Time zone", "Zona horaria"),
            device.zone +
                "\n" +
                if (device.automaticZone)
                    tr("Automatic · follows Android", "Automática · sigue a Android")
                else tr("Manual in Android", "Manual en Android"),
        )
        Hint(
            tr(
                "Manual alarms keep their local time. Events follow their calendar time zone.",
                "Las alarmas manuales conservan la hora local. Los eventos siguen la zona de su calendario.",
            ),
        )
        OutlinedButton({ a.settings(Settings.ACTION_DATE_SETTINGS) }, Modifier.fillMaxWidth()) {
            Text(tr("Date and time", "Fecha y hora"))
        }
        BatteryLink(a, device.background)
    }
}

@Composable
fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = value, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, Modifier.weight(1f))
        // The row owns the label, state and action for touch and assistive technologies.
        Switch(checked = value, onCheckedChange = null)
    }
}
