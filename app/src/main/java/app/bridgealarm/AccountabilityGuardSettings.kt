package app.bridgealarm

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
            "Emergency calls always work: the dialer and emergency screens are never blocked.",
            "Las llamadas de emergencia siempre funcionan: nunca se bloquean el marcador ni las pantallas de emergencia.",
        ),
        tr(
            "Limits: works best on Samsung, Xiaomi and Motorola; limited on Pixel. Holding the power button for 10–15 seconds restarts any phone, and no app can block that.",
            "Límites: funciona mejor en Samsung, Xiaomi y Motorola; es limitada en Pixel. Mantener pulsado el botón de encendido 10–15 segundos reinicia cualquier teléfono y ninguna app puede impedirlo.",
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
                TextButton({
                    disclosure = false
                    AccountabilityGuardService.setOptIn(a, true)
                    optedIn = true
                    openAccessibility()
                }) {
                    Text(tr("Agree and open Settings", "Aceptar y abrir Ajustes"))
                }
            },
            dismissButton = {
                TextButton({ disclosure = false }) { Text(tr("Not now", "Ahora no")) }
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
            Icon(Icons.Outlined.Shield, null, tint = colors.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    tr("Accountability Guard", "Guardia de responsabilidad"),
                    style = type.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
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
            OutlinedButton({ openAccessibility() }, Modifier.fillMaxWidth()) {
                Text(tr("Turn on in Android Settings", "Activar en Ajustes de Android"))
            }
        if (!optedIn && enabled)
            OutlinedButton({ openAccessibility() }, Modifier.fillMaxWidth()) {
                Text(tr("Turn off in Android Settings", "Desactivar en Ajustes de Android"))
            }
    }
}
