package app.bridgealarm

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect

internal const val GUARD_SWITCH_TAG = "accountability-guard-switch"
internal const val GUARD_DISCLOSURE_TAG = "accountability-guard-disclosure"

/** Exactly what the guard does, shown before Android's Accessibility settings ever open. */
internal fun guardDisclosure() =
    listOf(
        tr(
            "Accountability Guard uses Android's Accessibility service. It is optional and off until you turn it on.",
            "La Guardia de responsabilidad usa el servicio de Accesibilidad de Android. Es opcional y está desactivada hasta que la actives.",
        ),
        tr(
            "When it acts: only while a strict accountability alarm is ringing. The rest of the time it does nothing.",
            "Cuándo actúa: solo mientras suena una alarma con responsabilidad estricta. El resto del tiempo no hace nada.",
        ),
        tr(
            "What it does: closes the power menu and the pages that would uninstall, force-stop or disable Alarmoment, and brings the alarm back to the front.",
            "Qué hace: cierra el menú de apagado y las pantallas que desinstalarían, forzarían la detención o desactivarían Alarmoment, y vuelve a mostrar la alarma.",
        ),
        tr(
            "What it reads: short labels of the window in front, only to recognize those pages. Nothing is stored, logged or sent anywhere. No data is collected.",
            "Qué lee: etiquetas breves de la ventana visible, solo para reconocer esas pantallas. No se guarda, registra ni envía nada. No se recopilan datos.",
        ),
        tr(
            "Emergency calls: Alarmoment leaves emergency and phone apps untouched. Hardware 10–15 second force restarts and some device power menus cannot be blocked.",
            "Llamadas de emergencia: Alarmoment no interfiere con el marcador ni las pantallas de emergencia. Reinicios forzados por botón (10–15 s) y algunos menús de apagado no pueden bloquearse.",
        ),
    )

/** Settings panel: opt-in switch, Android's real status, and the disclosure before Settings. */
@Composable
internal fun AccountabilityGuardSettings(a: MainActivity) {
    var optedIn by remember { mutableStateOf(AccountabilityGuardService.optedIn(a)) }
    var enabled by remember { mutableStateOf(AccountabilityGuardService.isEnabled(a)) }
    var disclosure by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        enabled = AccountabilityGuardService.isEnabled(a)
        optedIn = AccountabilityGuardService.optedIn(a)
        onPauseOrDispose {}
    }
    fun openAccessibility() {
        try {
            a.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: ActivityNotFoundException) {}
    }
    if (disclosure)
        AlertDialog(
            onDismissRequest = { disclosure = false },
            modifier = Modifier.testTag(GUARD_DISCLOSURE_TAG),
            title = { Text(tr("Before you turn it on", "Antes de activarla")) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    for (line in guardDisclosure()) Text(line)
                }
            },
            confirmButton = {
                PlainButton({
                    disclosure = false
                    AccountabilityGuardService.setOptIn(a, true)
                    optedIn = true
                    openAccessibility()
                }) {
                    Text(tr("Agree and open Settings", "Aceptar y abrir Ajustes"))
                }
            },
            dismissButton = {
                PlainButton({ disclosure = false }) { Text(tr("Not now", "Ahora no")) }
            },
        )
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 17.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (LocalDensity.current.fontScale <= 1.3f)
                Illustration(Artwork.PADLOCK, Modifier.size(43.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                WholeWords(
                    tr("Accountability Guard", "Guardia de responsabilidad"),
                    style = type.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                WholeWords(
                    tr(
                        "Optional · Only during a strict accountability alarm",
                        "Opcional · Solo durante una alarma con responsabilidad estricta",
                    ),
                    style = type.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            Switch(
                optedIn,
                { on ->
                    if (on) disclosure = true
                    else {
                        AccountabilityGuardService.setOptIn(a, false)
                        optedIn = false
                    }
                },
                Modifier.testTag(GUARD_SWITCH_TAG),
            )
        }
        Text(
            if (enabled) tr("Android Accessibility: On", "Accesibilidad de Android: activada")
            else tr("Android Accessibility: Off", "Accesibilidad de Android: desactivada"),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = type.labelLarge,
            color = if (enabled) colors.primary else colors.onSurfaceVariant,
        )
        if (optedIn && !enabled)
            SoftButton({ openAccessibility() }, Modifier.fillMaxWidth()) {
                Text(tr("Turn on in Android Settings", "Activar en Ajustes de Android"))
            }
        if (!optedIn && enabled)
            SoftButton({ openAccessibility() }, Modifier.fillMaxWidth()) {
                Text(tr("Turn off in Android Settings", "Desactivar en Ajustes de Android"))
            }
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        DeviceOwnerSection(a)
        AdbCommandsSection(a)
    }
}

private fun copyCommand(a: MainActivity, text: String) {
    a.getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText("adb", text))
    Toast.makeText(a, tr("Command copied", "Comando copiado"), Toast.LENGTH_SHORT).show()
}

@Composable
private fun DeviceOwnerSection(a: MainActivity) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var owner by remember { mutableStateOf(DeviceOwnerLock.isDeviceOwner(a)) }
    val activeLock = AccountabilityLock.isStrictLockActive(a)
    LifecycleResumeEffect(Unit) {
        owner = DeviceOwnerLock.isDeviceOwner(a)
        onPauseOrDispose {}
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PlainButton({ expanded = !expanded }, Modifier.fillMaxWidth()) {
            Text(
                if (owner)
                    tr("ADB Device-Owner Lock: Active", "Bloqueo Device-Owner (ADB): activo")
                else
                    tr(
                        "Optional ADB / Wireless Debugging setup",
                        "Configuración opcional ADB / Depuración inalámbrica",
                    ),
                Modifier.weight(1f),
            )
        }
        if (expanded) {
            Text(
                tr(
                    "Device-Owner Lock Mode uses Android’s native kiosk lock (no Shizuku needed) and survives reboots. Provisioning via ADB requires no Google account on the phone during initial setup.",
                    "El modo Device-Owner usa el bloqueo nativo de Android (sin Shizuku) y sobrevive reinicios. Configurarlo por ADB requiere que no haya cuentas de Google en el teléfono durante el ajuste inicial.",
                ),
                style = type.bodySmall,
                color = colors.onSurfaceVariant,
            )
            val setup = DeviceOwnerLock.setupCommand(a.packageName)
            SoftButton({ copyCommand(a, setup) }, Modifier.fillMaxWidth()) {
                Text(tr("Copy Device-Owner command", "Copiar comando Device-Owner"))
            }
            if (owner)
                SoftButton(
                    {
                        if (DeviceOwnerLock.clearDeviceOwner(a)) owner = false
                    },
                    Modifier.fillMaxWidth(),
                    enabled = !activeLock,
                ) {
                    Text(
                        if (activeLock)
                            tr("Locked · solve alarm to remove", "Bloqueado · resuelve la alarma")
                        else tr("Remove Device Owner", "Quitar Device Owner"),
                    )
                }
        }
    }
}

@Composable
private fun AdbCommandsSection(a: MainActivity) {
    val commands = remember(a.packageName) { DeviceOwnerLock.reliabilityCommands(a.packageName) }
    val all = remember(commands) { commands.joinToString("\n") }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            tr("ADB reliability commands (optional)", "Comandos ADB de fiabilidad (opcional)"),
            style = type.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            tr(
                "Run over USB or Wireless Debugging to exempt Alarmoment from Doze and grant exact-alarm and overlay access without changing system apps.",
                "Ejecútalos por USB o Depuración inalámbrica para eximir a Alarmoment de Doze y permitir alarmas exactas y superposición sin modificar apps del sistema.",
            ),
            style = type.bodySmall,
            color = colors.onSurfaceVariant,
        )
        SoftButton({ copyCommand(a, all) }, Modifier.fillMaxWidth()) {
            Text(tr("Copy reliability commands", "Copiar comandos de fiabilidad"))
        }
    }
}

/** Play-safe subset: copyable Doze/appops ADB commands only (no Accessibility or Device Admin). */
@Composable
internal fun AdbReliabilityPanel(a: MainActivity) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 17.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PlainButton({ expanded = !expanded }, Modifier.fillMaxWidth()) {
            Text(
                tr("Advanced: ADB reliability commands", "Avanzado: comandos ADB de fiabilidad"),
                Modifier.weight(1f),
            )
        }
        if (expanded) AdbCommandsSection(a)
    }
}
