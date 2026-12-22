package app.bridgealarm

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

@Composable
fun SyncPaused(a: MainActivity) {
    Panel {
        Info(
            Icons.Outlined.SyncDisabled,
            tr("Phone auto-sync is off", "Sincronización automática desactivada"),
            tr(
                "Google Calendar may not receive changes. Alarms already on this phone still work.",
                "Google Calendar puede tardar en recibir cambios. Se conservan las alarmas del teléfono.",
            ),
            true,
        )
        OutlinedButton({ a.settings(Settings.ACTION_SYNC_SETTINGS) }, Modifier.fillMaxWidth()) {
            Text(tr("Review account sync", "Revisar sincronización"))
        }
    }
}

@Composable
fun CalendarHelp(a: MainActivity, status: CalendarStatus, background: BackgroundAccess) {
    TextButton({
        val summary = a.engine().diagnostics.summary()
        a.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Alarmoment", summary))
    }) { Text(tr("Copy diagnostic counts", "Copiar recuentos de diagnóstico")) }
    val incomplete = status.read == CalendarRead.PARTIAL
    val title =
        when {
            status.deviceSync == false ->
                tr("Phone auto-sync is off", "Sincronización automática desactivada")
            status.read == CalendarRead.DISABLED ->
                tr("Check calendar sync", "Revisa la sincronización del calendario")
            status.read == CalendarRead.UNAVAILABLE ->
                tr("Calendar unavailable", "Calendario no disponible")
            incomplete -> tr("Some events may be missing", "Pueden faltar eventos")
            status.rechecking > 0 -> tr("Checking changes", "Verificando cambios")
            status.errors > 0 -> tr("Review alarm permissions", "Revisa los permisos de alarma")
            status.read == CalendarRead.EMPTY ->
                tr(
                    "No upcoming events for alarms on this phone",
                    "No hay próximas citas para alarmas en este teléfono",
                )
            else -> tr("Missing an event?", "¿Falta alguna cita?")
        }
    val details =
        when {
            status.deviceSync == false ->
                tr(
                    "Review automatic sync in Android. Saved alarms still work. This app cannot change that setting.",
                    "Revisa la sincronización automática en Android. Las alarmas guardadas siguen activas. La app no puede cambiar ese ajuste.",
                )
            status.read == CalendarRead.DISABLED ->
                tr(
                    "In Google Calendar on this phone, open Settings, choose this calendar and turn on Sync.",
                    "En Google Calendar de este teléfono, abre Ajustes, elige este calendario y activa Sincronizar.",
                )
            status.read == CalendarRead.UNAVAILABLE ->
                tr(
                    "Android could not provide the event list. Check this account in Google Calendar and try again.",
                    "Android no entregó la lista. Revisa esta cuenta en Google Calendar y vuelve a intentarlo.",
                )
            status.rechecking > 0 ->
                tr(
                    "Some entries are being checked again. Alarms stay on while the phone verifies changes.",
                    "Se están revisando algunas citas. Se conservan las alarmas mientras el teléfono verifica los cambios.",
                )
            status.errors > 0 ->
                tr(
                    "Check exact alarm access in Android. You can also review it in Settings in Alarmoment.",
                    "Comprueba el permiso de alarmas exactas de Android. También puedes revisarlo en Ajustes de Alarmoment.",
                )
            else ->
                tr(
                    "After a move, check the event’s calendar and account in Google Calendar on this phone. Make sure Sync is on for that calendar.",
                    "Si moviste una cita, revisa su calendario y cuenta en Google Calendar de este teléfono. Comprueba que ese calendario tenga Sincronizar activado.",
                )
        }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var copied by remember(status, background) { mutableStateOf(false) }
    Panel {
        Info(Icons.Outlined.Sync, title, details, status.needsHelp)
        if (status.errors > 0 && Build.VERSION.SDK_INT >= 31 && !a.exact()) {
            OutlinedButton(
                { a.settings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM) },
                Modifier.fillMaxWidth(),
            ) {
                Text(tr("Review exact alarms", "Revisar alarmas exactas"))
            }
        }
        BatteryLink(a, background)
        CalendarLink(a)
        TextButton({ a.settings(Settings.ACTION_SYNC_SETTINGS) }, Modifier.fillMaxWidth()) {
            Text(tr("Account sync settings", "Sincronización de la cuenta"))
        }
        HorizontalDivider()
        TextButton({ expanded = !expanded }, Modifier.fillMaxWidth()) {
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
            Spacer(Modifier.width(8.dp))
            Text(tr("Connection details", "Detalles de conexión"))
        }
        AnimatedVisibility(expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val message =
                    status.compact(BuildConfig.VERSION_NAME, Build.VERSION.RELEASE) +
                        "\n" +
                        background.summary()
                Text(message, style = type.bodySmall)
                Hint(
                    tr(
                        "Only counts and settings. No email, calendar names, event titles or times. Nothing is sent.",
                        "Solo cifras y ajustes. Sin correos, nombres de calendarios, títulos ni horarios. No se envía nada.",
                    ),
                )
                OutlinedButton(
                    {
                        a.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(
                                ClipData.newPlainText("Alarmoment", message),
                            )
                        copied = true
                    },
                    Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (copied) tr("Status copied", "Estado copiado")
                        else tr("Copy status", "Copiar estado"),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        }
    }
}
