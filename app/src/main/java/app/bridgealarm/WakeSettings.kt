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
    SoundPanel(a)
    AlarmVolume(a, o, ::update)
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
        Toggle(tr("Pause sound during challenges", "Pausar el sonido durante el reto"), o.quiet) {
            update(o.copy(quiet = it))
        }
        if (o.quiet) {
            Choices(listOf(15, 30, 45, 60), o.quietSeconds, { "$it s" }) {
                update(o.copy(quietSeconds = it))
            }
            Hint(
                tr(
                    "One pause per alarm. Sound returns when time runs out, you leave the challenge or you make a mistake.",
                    "Una pausa por alarma. El sonido vuelve al terminar el tiempo, si sales del reto o si te equivocas.",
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
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, Modifier.weight(1f))
        Switch(value, change, Modifier.semantics { contentDescription = label })
    }
}
