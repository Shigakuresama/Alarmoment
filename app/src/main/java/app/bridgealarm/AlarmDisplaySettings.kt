package app.bridgealarm

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.core.content.edit
import androidx.core.net.toUri

@Composable
internal fun AlarmDisplaySettings(a: MainActivity, device: DeviceStatus) {
    val access = device.screenStep?.access(device)
    val prefs = a.engine().prefs
    var checked by remember(a.tick) { mutableStateOf(AlarmDisplay.enabled(a)) }
    var overCalls by remember(a.tick) { mutableStateOf(AlarmDisplay.duringCalls(a)) }
    // Each stored outcome bumps this, so the last-outcome row below never goes stale.
    val recorded by AlarmDisplay.records.collectAsState()
    Panel {
        Info(
            Artwork.APP,
            tr("Full-screen alarms", "Alarmas a pantalla completa"),
            when {
                access != null -> access.explanation
                checked && overCalls ->
                    tr(
                        "Your challenge opens full screen on the lock screen and while you’re using another app, even during a call.",
                        "El reto se abre a pantalla completa con el teléfono bloqueado y mientras usas otra app, incluso durante una llamada.",
                    )
                checked ->
                    tr(
                        "Your challenge opens full screen on the lock screen and while you’re using another app. Calls stay in front.",
                        "El reto se abre a pantalla completa con el teléfono bloqueado y mientras usas otra app. Las llamadas siguen en primer plano.",
                    )
                // Access is already allowed, for example for bubbles: only the switch is missing.
                AlarmDisplay.available && device.canAlert && AlarmDisplay.granted(a) ->
                    tr(
                        "Your challenge opens when the screen is locked. Android already allows Display over other apps: turn on Open over other apps below so it also opens full screen while you use another app.",
                        "El reto se abre con la pantalla bloqueada. Android ya permite Mostrar sobre otras apps: activa Abrir sobre otras apps abajo para que también se abra a pantalla completa mientras usas otra app.",
                    )
                else ->
                    tr(
                        "Your challenge opens when the screen is locked. While you use another app, Android shows only an alert until you allow Display over other apps.",
                        "El reto se abre con la pantalla bloqueada. Mientras usas otra app, Android solo muestra un aviso hasta que permitas Mostrar sobre otras apps.",
                    )
            },
            warm = !device.canShowAlarmScreen || device.overAppsWanted,
        )
        // Missing access blocks turning it on. It must never prevent turning it off.
        if (AlarmDisplay.available && (checked || device.canAlert)) {
            OverAppsSwitch(a, checked) { on ->
                prefs.edit { putBoolean(AlarmDisplay.PREFERENCE, on) }
                checked = on && device.canAlert && AlarmDisplay.granted(a)
            }
        }
        val chosenOn = AlarmDisplay.choice(a) == true
        if (AlarmDisplay.available && chosenOn) {
            OverCallsSwitch(overCalls) { on ->
                prefs.edit { putBoolean(AlarmDisplay.DURING_CALLS, on) }
                overCalls = on
            }
        }
        if (chosenOn)
            recorded.let { AlarmDisplay.last(a) }?.let { (at, outcome) -> LastOverApps(at, outcome) }
        if (access != null) {
            SoftButton({ access.request(a) }) { Text(access.action) }
        } else {
            PlainButton({ a.openAlarmChannel() }) {
                Text(tr("Review alarm alerts", "Revisar avisos"))
            }
        }
    }
}

internal val overAppsLabel
    get() = tr("Open over other apps", "Abrir sobre otras apps")

/**
 * Opens Android's Display over other apps page for this app. [done] receives whether access was
 * granted on return. Returns a launcher; null result means the page could not open.
 */
@Composable
internal fun rememberOverAppsRequest(
    a: MainActivity,
    done: (Boolean) -> Unit,
): () -> Boolean {
    val grant =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            done(AlarmDisplay.granted(a))
        }
    return {
        runCatching {
                grant.launch(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        "package:${a.packageName}".toUri(),
                    ),
                )
            }
            .isSuccess
    }
}

internal val overAppsExplanation
    get() =
        tr(
            "Android only lets an alarm open full screen over the app you’re using after you allow Display over other apps. Calls stay in front unless you turn on Open even during calls. Alarmoment doesn’t read your screen or track which app is open.",
            "Android solo permite que una alarma se abra a pantalla completa sobre la app que usas si permites Mostrar sobre otras apps. Las llamadas siguen en primer plano, salvo que actives Abrir también durante llamadas. Alarmoment no lee tu pantalla ni registra qué app está abierta.",
        )

@Composable
private fun OverAppsSwitch(a: MainActivity, checked: Boolean, setEnabled: (Boolean) -> Unit) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    var cannotOpen by rememberSaveable { mutableStateOf(false) }
    val request = rememberOverAppsRequest(a) { granted -> if (granted) setEnabled(true) }
    val label = overAppsLabel
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(checked, role = Role.Switch) {
            cannotOpen = false
            when {
                !it -> setEnabled(false)
                AlarmDisplay.granted(a) -> setEnabled(true)
                else -> confirm = true
            }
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
    val appName = a.getString(R.string.app_name)
    AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(label) },
        text = {
            Text(
                overAppsExplanation +
                    "\n\n" +
                    tr(
                        "Choose $appName in Android settings and allow access.",
                        "Elige $appName en los ajustes de Android y permite el acceso.",
                    ),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            PlainButton({
                confirm = false
                if (!request()) cannotOpen = true
            }) {
                Text(tr("Open settings", "Abrir ajustes"))
            }
        },
        dismissButton = {
            // An explicit off survives a later grant, for example one made for bubbles.
            PlainButton({
                confirm = false
                setEnabled(false)
            }) {
                Text(tr("Keep off", "Mantener desactivado"))
            }
        },
    )
}

internal val overCallsLabel
    get() = tr("Open even during calls", "Abrir también durante llamadas")

/** Off by default: a call or voice/video chat keeps the alarm as a notification. */
@Composable
private fun OverCallsSwitch(checked: Boolean, set: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(checked, role = Role.Switch) { set(it) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(overCallsLabel, style = type.titleMedium)
            Text(
                tr(
                    "The challenge covers video and voice calls too. The call keeps going behind it.",
                    "El reto también cubre las videollamadas y llamadas de voz. La llamada sigue detrás.",
                ),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(checked, null)
    }
}

/** Home asks once Android access is missing. Notifications only records an explicit off. */
@Composable
internal fun OverAppsPrompt(a: MainActivity) {
    var cannotOpen by rememberSaveable { mutableStateOf(false) }
    val request = rememberOverAppsRequest(a) { granted ->
        if (granted) a.engine().prefs.edit { putBoolean(AlarmDisplay.PREFERENCE, true) }
        a.tick++
    }
    Panel {
        Info(
            Artwork.APP,
            tr("Let alarms open full screen", "Abre las alarmas a pantalla completa"),
            tr(
                "While you use another app, an alarm shows only a notification. Allow it to open full screen over the app instead.",
                "Mientras usas otra app, la alarma solo muestra una notificación. Permite que se abra a pantalla completa sobre la app.",
            ),
            warm = true,
        )
        if (cannotOpen)
            Hint(
                tr(
                    "This phone couldn’t open Display over other apps. Tap Open challenge on the alarm alert instead.",
                    "Este teléfono no pudo abrir Mostrar sobre otras apps. Toca Abrir reto en el aviso de alarma.",
                ),
            )
        // At a large text size the second button takes its own line instead of breaking its words.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MainButton({
                if (AlarmDisplay.granted(a)) {
                    AlarmDisplay.choose(a, true)
                    a.tick++
                } else if (!request()) cannotOpen = true
            }) {
                Text(tr("Allow", "Permitir"))
            }
            PlainButton({
                a.engine().prefs.edit { putBoolean(AlarmDisplay.PREFERENCE, false) }
                a.tick++
            }) {
                Text(tr("Notifications only", "Solo notificaciones"))
            }
        }
    }
}

/** What happened the last time an alarm rang while the phone was in use. */
@Composable
private fun LastOverApps(at: Long, outcome: AlarmDisplay.Outcome) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val time =
        android.text.format.DateUtils.formatDateTime(
            ctx,
            at,
            android.text.format.DateUtils.FORMAT_SHOW_TIME or
                android.text.format.DateUtils.FORMAT_SHOW_DATE or
                android.text.format.DateUtils.FORMAT_ABBREV_MONTH,
        )
    val text =
        when (outcome) {
            AlarmDisplay.Outcome.OPENED ->
                tr("Last alarm while you used the phone ($time): opened full screen.", "Última alarma mientras usabas el teléfono ($time): se abrió a pantalla completa.")
            AlarmDisplay.Outcome.ASSISTED ->
                tr(
                    "Last alarm while you used the phone ($time): opened full screen on the second try.",
                    "Última alarma mientras usabas el teléfono ($time): se abrió a pantalla completa al segundo intento.",
                )
            AlarmDisplay.Outcome.BLOCKED ->
                tr(
                    "Last alarm while you used the phone ($time): Android kept it as a notification.",
                    "Última alarma mientras usabas el teléfono ($time): Android la dejó como notificación.",
                )
            AlarmDisplay.Outcome.CALL ->
                tr(
                    "Last alarm while you used the phone ($time): stayed a notification during a call or voice chat.",
                    "Última alarma mientras usabas el teléfono ($time): se quedó como notificación durante una llamada o chat de voz.",
                )
            AlarmDisplay.Outcome.NOTIFICATIONS,
            AlarmDisplay.Outcome.CHANNEL ->
                tr(
                    "Last alarm while you used the phone ($time): alarm alerts were turned down.",
                    "Última alarma mientras usabas el teléfono ($time): los avisos de alarma estaban desactivados.",
                )
            AlarmDisplay.Outcome.NO_ACCESS ->
                tr(
                    "Last alarm while you used the phone ($time): Display over other apps was off.",
                    "Última alarma mientras usabas el teléfono ($time): Mostrar sobre otras apps estaba desactivado.",
                )
        }
    Text(text, style = MaterialTheme.typography.bodySmall)
}
