package app.bridgealarm

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private val galaxy
    get() = Build.MANUFACTURER.equals("samsung", ignoreCase = true)

/** Android 9–11 list battery optimization separately; later versions keep it in App info. */
internal fun BackgroundAccess.legacyBatteryList() = Build.VERSION.SDK_INT < 31 && !restricted

/** The button text that matches the screen [openBatterySettings] opens. */
internal fun BackgroundAccess.batterySettingsLabel() =
    if (legacyBatteryList()) tr("Battery optimization", "Optimización de batería")
    else tr("App info & battery", "Información y batería")

internal fun MainActivity.openBatterySettings(background: BackgroundAccess) =
    settings(
        if (background.legacyBatteryList())
            Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS
        else Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
    )

// Samsung publishes this optional shortcut for Device Care. Older or carrier
// versions may not provide it. Never try to modify a user's exception list.
private fun MainActivity.openNeverSleeping() = runCatching {
    startActivity(
        Intent("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY")
            .setPackage("com.samsung.android.lool")
            .putExtra("activity_type", 2),
    )
}
    .isSuccess

private fun PowerState.title() =
    when (this) {
        PowerState.RESTRICTED -> tr("Background use restricted", "Segundo plano restringido")
        PowerState.SAVER ->
            tr("Battery saver can delay updates", "El ahorro puede retrasar los cambios")
        PowerState.OPTIMIZED -> tr("Battery · Optimized", "Batería · Optimizada")
        PowerState.UNRESTRICTED -> tr("Battery · Unrestricted", "Batería · Sin restricciones")
    }

private fun PowerState.description() =
    when (this) {
        PowerState.RESTRICTED ->
            tr(
                "Android may block alarms and calendar updates. Allow background use for Alarmoment.",
                "Android puede bloquear alarmas y cambios de calendario. Permite el uso de Alarmoment en segundo plano.",
            )
        PowerState.SAVER ->
            tr(
                "Battery saver is on. New events and changes may wait until you wake your phone.",
                "El ahorro está activo. Las citas y los cambios pueden esperar hasta que actives el teléfono.",
            )
        PowerState.OPTIMIZED ->
            tr(
                "Android can delay calendar changes while your phone is idle or saving power.",
                "Android puede aplazar los cambios del calendario durante el reposo o el ahorro de batería.",
            )
        PowerState.UNRESTRICTED ->
            tr(
                "Android allows Alarmoment to check for changes while the phone is idle.",
                "Android permite que Alarmoment revise los cambios con el teléfono en reposo.",
            )
    }

@Composable
fun BatteryLink(a: MainActivity, background: BackgroundAccess) {
    var open by rememberSaveable { mutableStateOf(false) }
    val state = background.state
    val warning = state == PowerState.SAVER || state == PowerState.RESTRICTED
    val label = state.title()
    Surface(
        onClick = { open = true },
        shape = MaterialTheme.shapes.large,
        color =
            when {
                warning -> colors.tertiaryContainer
                state == PowerState.UNRESTRICTED -> colors.secondaryContainer
                else -> colors.surfaceContainerHigh
            },
        contentColor =
            when {
                warning -> colors.onTertiaryContainer
                state == PowerState.UNRESTRICTED -> colors.onSecondaryContainer
                else -> colors.onSurface
            },
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).semantics { role = Role.Button },
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (warning) Icons.Outlined.WarningAmber else Icons.Outlined.BatteryFull, null)
            Text(label, Modifier.weight(1f), style = type.labelLarge)
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                tr("Battery options", "Opciones de batería"),
            )
        }
    }
    if (open) {
        Dialog(
            onDismissRequest = { open = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                modifier = Modifier.widthIn(max = 510.dp).padding(16.dp),
                shape = MaterialTheme.shapes.extraLarge,
                color = colors.surface,
            ) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            tr("Background updates", "Cambios en segundo plano"),
                            modifier = Modifier.weight(1f).semantics { heading() },
                            style = type.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        IconButton({ open = false }) {
                            Icon(Icons.Outlined.Close, tr("Close", "Cerrar"))
                        }
                    }
                    BatterySteps(a, background, label, warning)
                }
            }
        }
    }
}

@Composable
private fun BatterySteps(
    a: MainActivity,
    background: BackgroundAccess,
    label: String,
    warning: Boolean,
) {
    Column(
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            label,
            style = type.titleMedium,
            color = if (warning) colors.tertiary else colors.primary,
        )
        Text(background.state.description(), style = type.bodyMedium)
    }
    val legacyList = Build.VERSION.SDK_INT < 31 && !background.restricted
    if (background.state != PowerState.UNRESTRICTED) {
        Text(
            if (legacyList)
                tr(
                    "In Battery optimization, choose All apps → Alarmoment → Don’t optimize → Done.",
                    "En Optimización de batería, elige Todas las apps → Alarmoment → No optimizar → Listo.",
                )
            else if (Build.VERSION.SDK_INT < 31)
                tr(
                    "Open Advanced → Battery → Background restriction and allow background use.",
                    "Abre Opciones avanzadas → Batería → Restricción en segundo plano y permite el uso en segundo plano.",
                )
            else if (galaxy || Build.VERSION.SDK_INT < 34)
                tr(
                    "In App info, open Battery and choose Unrestricted if available.",
                    "En Información de la app, abre Batería y elige Sin restricciones si aparece.",
                )
            else
                tr(
                    "In App battery usage, turn on Allow background usage. Tap its name and choose Unrestricted. Some phones call this Battery.",
                    "En Uso de batería de la app, activa Permitir uso en segundo plano. Toca el texto y elige Sin restricciones. En otros teléfonos aparece Batería.",
                ),
            style = type.bodyMedium,
        )
        Hint(
            tr(
                "This can use more battery. You can change it back at any time.",
                "Puede aumentar el consumo. Puedes cambiar esta opción cuando quieras.",
            ),
        )
    }
    OutlinedButton({ a.openBatterySettings(background) }, Modifier.fillMaxWidth()) {
        Text(
            if (legacyList) tr("Battery optimization", "Optimización de batería")
            else tr("App info & battery", "Información y batería"),
        )
    }
    if (galaxy) {
        var manual by rememberSaveable { mutableStateOf(false) }
        HorizontalDivider()
        Text(tr("On your Galaxy", "En tu Galaxy"), style = type.titleMedium)
        Hint(
            tr(
                "Keep Alarmoment and Google Calendar out of deep sleep. Check Never sleeping apps in Device care.",
                "Evita que Alarmoment y Google Calendar entren en suspensión profunda. Revisa las aplicaciones sin suspensión en Cuidado del dispositivo.",
            ),
        )
        if (manual) {
            Text(
                tr(
                    "Open Settings → Device care → Battery → Background usage limits → Never sleeping apps.",
                    "Abre Ajustes → Cuidado del dispositivo → Batería → Límites de uso en segundo plano → Aplicaciones sin suspensión.",
                ),
                style = type.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        } else {
            OutlinedButton({ manual = !a.openNeverSleeping() }, Modifier.fillMaxWidth()) {
                Text(tr("Never sleeping apps", "Aplicaciones sin suspensión"))
            }
        }
    }
    HorizontalDivider()
    Hint(
        tr(
            "For a new event, wait for Alarmoment to confirm the time and challenge. Google Calendar may still be syncing.",
            "Para una cita nueva, espera a que Alarmoment confirme la hora y el reto. Google Calendar puede seguir sincronizando.",
        ),
    )
}
