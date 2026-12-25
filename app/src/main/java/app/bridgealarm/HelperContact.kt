package app.bridgealarm

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.DialogProperties

/** A phone number is for the system dialer only. Never accept service codes, extensions or URLs. */
internal fun dialNumber(text: String): String? {
    if (text.isBlank()) return ""
    val number = text.replace(Regex("[ ()\\-.]"), "")
    return number.takeIf { Regex("\\+?[0-9]{5,15}").matches(it) }
}

@Composable
internal fun HelperContact(a: MainActivity, g: AlarmGroup, me: String, stored: String) {
    val other = g.other(me)
    var editing by remember { mutableStateOf(false) }
    if (editing) {
        var value by remember { mutableStateOf(stored) }
        val number = dialNumber(value)
        AlertDialog(
            onDismissRequest = { editing = false },
            modifier = Modifier.safeDrawingPadding().imePadding(),
            properties = DialogProperties(decorFitsSystemWindows = false),
            title = { Text(tr("Phone for @$other", "Teléfono de @$other")) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        tr(
                            "Optional. This number stays on this phone. During a check-in you can open the dialer and choose whether to call.",
                            "Opcional. El número se queda en este teléfono. Durante un reto puedes abrir el marcador y decidir si llamas.",
                        ),
                    )
                    OutlinedTextField(
                        value,
                        { value = it.take(28) },
                        Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(tr("Phone number", "Número de teléfono")) },
                        isError = number == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    )
                    if (number == null)
                        Hint(
                            tr(
                                "Enter 5–15 digits with an optional country code.",
                                "Escribe de 5 a 15 dígitos. Puedes incluir el prefijo del país.",
                            ),
                        )
                    if (stored.isNotEmpty())
                        PlainButton({ value = "" }) { Text(tr("Clear number", "Quitar número")) }
                }
            },
            confirmButton = {
                PlainButton(
                    {
                        if (number != null) a.groups().setContact(g.id, number)
                        editing = false
                    },
                    enabled = number != null && number != stored,
                ) {
                    Text(
                        if (number == "" && stored.isNotEmpty()) tr("Remove", "Quitar")
                        else tr("Save on this phone", "Guardar aquí"),
                    )
                }
            },
            dismissButton = { PlainButton({ editing = false }) { Text(tr("Cancel", "Cancelar")) } },
        )
    }
    PlainButton({ editing = true }) {
        Icon(Icons.Outlined.Phone, null)
        Spacer(Modifier.width(8.dp))
        Text(
            if (stored.isEmpty()) tr("Add a phone number", "Añadir teléfono")
            else tr("Change phone for @$other", "Cambiar teléfono de @$other"),
        )
    }
}

@Composable
internal fun FriendDialer(a: RingActivity, alarm: Alarm, number: String) {
    var review by remember { mutableStateOf(false) }
    var missing by remember { mutableStateOf(false) }
    if (review) {
        AlertDialog(
            onDismissRequest = { review = false },
            title = { Text(tr("Open the dialer?", "¿Abrir el marcador?")) },
            text = {
                Text(
                    (if (number.isEmpty()) "" else "$number\n\n") +
                        if (alarm.strictAccountability)
                            tr(
                                "Choose whether to place the call in Phone. Your check-in stays locked. Come back to Alarmoment for your friend’s code.",
                                "Elige si quieres llamar en Teléfono. El reto sigue bloqueado. Vuelve a Alarmoment para introducir el código de tu amigo.",
                            )
                        else
                            tr(
                                "Choose whether to place the call in Phone. Your check-in stays open. Come back to Alarmoment for the code or safety stop.",
                                "Elige si quieres llamar en Teléfono. El reto queda pendiente. Vuelve a Alarmoment para introducir el código o usar la parada segura.",
                            ),
                )
            },
            confirmButton = {
                PlainButton({
                    review = false
                    if (
                        !a.getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked
                    ) {
                        val prevLeave = RingActivity.leaveAllowedUntil
                        val dial = Intent(Intent.ACTION_DIAL)
                        if (number.isNotBlank() && dialNumber(number) == number)
                            dial.data = Uri.fromParts("tel", number, null)
                        val dialPkg = dial.resolveActivity(a.packageManager)?.packageName
                        try {
                            RingActivity.allowLeave(a)
                            DeviceOwnerLock.allowDialerTemporarily(a, dialPkg)
                            a.startActivity(dial)
                            if (a.engine().options.read().quiet) a.engine().audio.interact(alarm.id)
                        } catch (_: ActivityNotFoundException) {
                            RingActivity.restoreLeave(prevLeave)
                            DeviceOwnerLock.restoreAlarmOnly(a)
                            missing = true
                        } catch (_: SecurityException) {
                            RingActivity.restoreLeave(prevLeave)
                            DeviceOwnerLock.restoreAlarmOnly(a)
                            missing = true
                        }
                    }
                }) {
                    Text(tr("Open Phone", "Abrir Teléfono"))
                }
            },
            dismissButton = { PlainButton({ review = false }) { Text(tr("Cancel", "Cancelar")) } },
        )
    }
    PlainButton({ review = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Icon(Icons.Outlined.Phone, null)
        Spacer(Modifier.width(8.dp))
        Text(tr("Call my friend", "Llamar a mi amigo"))
    }
    if (missing) Hint(tr("No phone app is available.", "No hay una app de teléfono disponible."))
}
