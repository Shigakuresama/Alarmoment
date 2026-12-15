package app.bridgealarm

import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

@Composable
fun WakeSettings(a: MainActivity, v: ViewData, device: DeviceStatus, calendars: () -> Unit) {
    val store = a.engine().options
    var o by remember { mutableStateOf(store.read()) }
    fun update(next: WakeOptions) {
        store.save(next)
        o = next
    }
    val list =
        v.choices
            .mapNotNull { cal ->
                v.sources.find { it.id == cal.id }?.let { cal.name + " · " + it.task.label() }
            }
            .joinToString("\n")
    Panel {
        Info(
            Icons.Outlined.DateRange,
            tr("Alarm calendars", "Calendarios de alarma"),
            list.ifBlank {
                tr(
                    "Choose which events ring and how you wake up.",
                    "Elige qué eventos suenan y con qué reto.",
                )
            },
        )
        Action(tr("Calendars & challenges", "Calendarios y retos"), action = calendars)
    }
    SoundPanel(a)
    DisplayPanel(a, o, ::update)
    Panel {
        Info(
            Icons.Outlined.Snooze,
            tr("Snooze", "Posponer"),
            tr("Ring again after", "Volver a sonar en"),
            true,
        )
        Choices(
            listOf(0, 1, 5, 10, 15, 30),
            o.minutes,
            { if (it == 0) tr("Off", "No") else "$it min" },
        ) {
            update(o.copy(minutes = it))
        }
        if (o.minutes > 0) {
            Hint(tr("Maximum snoozes per alarm", "Máximo por alarma"))
            Choices(listOf(1, 2, 3, 5), o.limit, { it.toString() }) { update(o.copy(limit = it)) }
        }
        HorizontalDivider()
        Toggle(tr("Quiet while typing", "Silencio al escribir"), o.quiet) {
            update(o.copy(quiet = it))
        }
        if (o.quiet) {
            Choices(listOf(15, 30, 45, 60), o.quietSeconds, { "$it s" }) {
                update(o.copy(quietSeconds = it))
            }
            Hint(
                tr(
                    "Once per ring. A wrong answer restarts the sound. A correct answer stops it immediately.",
                    "Una vez por timbre. Una respuesta incorrecta reactiva el sonido. Acertar lo detiene al instante.",
                ),
            )
        }
        Toggle(tr("Vibrate", "Vibrar"), o.vibrate) { update(o.copy(vibrate = it)) }
        Text(tr("Gradual volume", "Volumen gradual"), style = type.titleMedium)
        Choices(
            listOf(0, 15, 30, 60, 90),
            o.fadeSeconds,
            {
                if (it == 0) tr("Off", "No") else "$it s"
            },
        ) {
            update(o.copy(fadeSeconds = it))
        }
        Hint(
            tr(
                "Rises from 20% to your alarm volume.",
                "Sube desde el 20 % hasta tu volumen de alarma.",
            ),
        )
    }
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
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, Modifier.weight(1f))
        Switch(value, change, Modifier.semantics { contentDescription = label })
    }
}
