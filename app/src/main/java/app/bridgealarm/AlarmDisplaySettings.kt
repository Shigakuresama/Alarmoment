package app.bridgealarm

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhonelinkLock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.net.toUri

@Composable
internal fun AlarmDisplaySettings(a: MainActivity, device: DeviceStatus) {
    val prefs = a.engine().prefs
    var checked by
        remember(a.tick) {
            mutableStateOf(
                prefs.getBoolean(AlarmDisplay.PREFERENCE, false) && AlarmDisplay.granted(a),
            )
        }
    Panel {
        Info(
            Icons.Outlined.PhonelinkLock,
            tr("Full-screen alarms", "Alarmas a pantalla completa"),
            when {
                !device.notifications ->
                    tr(
                        "Notifications are off. An alarm may sound without a visible alert.",
                        "Las notificaciones están desactivadas. Una alarma puede sonar sin que veas el aviso.",
                    )
                device.disabledChannel ->
                    tr(
                        "Set alarms to Alerting and enable Pop on screen so the challenge can appear.",
                        "Elige Alertas y activa Mostrar en pantalla para que aparezca el reto.",
                    )
                !device.full ->
                    tr(
                        "Allow full-screen alarms to open the challenge on your lock screen.",
                        "Permite la pantalla completa para abrir el reto en la pantalla bloqueada.",
                    )
                checked ->
                    tr(
                        "Your challenge can open on the lock screen or while you’re using another app. Calls stay in front.",
                        "El reto puede abrirse con el teléfono bloqueado o mientras usas otra app. Las llamadas siguen en primer plano.",
                    )
                else ->
                    tr(
                        "Your challenge opens when the screen is locked. In another app, tap Open challenge on the alarm alert.",
                        "El reto se abre con la pantalla bloqueada. Si usas otra app, toca Abrir reto en el aviso de alarma.",
                    )
            },
            warm = !device.canShowAlarmScreen,
        )
        // Missing access blocks opt-in. It must never prevent withdrawing earlier consent.
        if (AlarmDisplay.available && (checked || device.canShowAlarmScreen)) {
            OverAppsSwitch(a, checked) { on ->
                checked = on && device.canShowAlarmScreen && AlarmDisplay.granted(a)
                prefs.edit { putBoolean(AlarmDisplay.PREFERENCE, checked) }
            }
        }
        when {
            !device.notifications ->
                OutlinedButton({
                    if (Build.VERSION.SDK_INT >= 33)
                        a.ask(android.Manifest.permission.POST_NOTIFICATIONS)
                    else a.settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                }) {
                    Text(tr("Allow notifications", "Permitir notificaciones"))
                }
            device.disabledChannel ->
                OutlinedButton({ a.openAlarmChannel() }) {
                    Text(tr("Review alarm alerts", "Revisar avisos"))
                }
            !device.full && Build.VERSION.SDK_INT >= 34 ->
                OutlinedButton({
                    a.settings(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
                }) {
                    Text(tr("Allow full-screen alarms", "Permitir pantalla completa"))
                }
            else ->
                TextButton({ a.openAlarmChannel() }) {
                    Text(tr("Review alarm alerts", "Revisar avisos"))
                }
        }
    }
}

@Composable
private fun OverAppsSwitch(a: MainActivity, checked: Boolean, setEnabled: (Boolean) -> Unit) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    var cannotOpen by rememberSaveable { mutableStateOf(false) }
    val grant =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            setEnabled(AlarmDisplay.granted(a))
        }
    val label = tr("Open over other apps", "Abrir sobre otras apps")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(checked, role = Role.Switch) {
            cannotOpen = false
            if (it) confirm = true else setEnabled(false)
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, Modifier.weight(1f), style = type.titleMedium)
        Switch(checked, null)
    }
    if (cannotOpen && !checked)
        Hint(
            tr(
                "This phone couldn’t open Display over other apps. Tap Open challenge on the alarm alert instead.",
                "Este teléfono no pudo abrir Mostrar sobre otras apps. Toca Abrir reto en el aviso de alarma.",
            ),
        )
    if (!confirm) return
    val granted = AlarmDisplay.granted(a)
    val appName = a.getString(R.string.app_name)
    AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(label) },
        text = {
            Text(
                tr(
                    "With Display over other apps, a ringing alarm can interrupt the app you’re using. This feature doesn’t read your screen or track which app is open.",
                    "Con Mostrar sobre otras apps, una alarma puede interrumpir la app que usas. Esta función no lee la pantalla ni registra qué app está abierta.",
                ) +
                    "\n\n" +
                    if (granted)
                        tr(
                            "You can turn this off at any time in Alarm setup.",
                            "Puedes desactivarlo en cualquier momento en Configurar alarmas.",
                        )
                    else
                        tr(
                            "Choose $appName in Android settings and allow access. If you leave it off, tap the alarm alert to open the challenge.",
                            "Elige $appName en los ajustes de Android y permite el acceso. Si lo dejas desactivado, toca el aviso para abrir el reto.",
                        ),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton({
                confirm = false
                if (granted) setEnabled(true)
                else
                    runCatching {
                        grant.launch(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                "package:${a.packageName}".toUri(),
                            ),
                        )
                    }
                        .onFailure {
                            setEnabled(false)
                            cannotOpen = true
                        }
            }) {
                Text(
                    if (granted) tr("Turn on", "Activar") else tr("Open settings", "Abrir ajustes"),
                )
            }
        },
        dismissButton = {
            TextButton({ confirm = false }) { Text(tr("Leave off", "Dejar desactivado")) }
        },
    )
}
