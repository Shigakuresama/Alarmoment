package app.bridgealarm

import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

internal fun LazyListScope.preferences(
    a: MainActivity,
    status: DeviceStatus,
    open: (Destination) -> Unit,
) {
    item { Heading(tr("Settings", "Ajustes")) }
    guideItem(a, Destination.SETTINGS)
    item {
        val missing = SetupStep.outstanding(status)
        Panel(Modifier.clickable(role = Role.Button) { open(Destination.SETUP) }) {
            Info(
                if (missing.isEmpty() && !status.muted && !status.totalSilence)
                    Icons.Outlined.CheckCircle
                else Icons.Outlined.Tune,
                Destination.SETUP.label,
                when {
                    !status.exact -> tr("Exact alarms are off", "Alarmas exactas desactivadas")
                    status.totalSilence ->
                        tr(
                            "Total silence can mute alarms",
                            "El silencio total puede silenciar alarmas",
                        )
                    status.muted -> tr("Alarm volume is off", "Volumen de alarma apagado")
                    missing.isNotEmpty() ->
                        tr(
                            "Review access and test your alarm",
                            "Revisa los permisos y prueba tu alarma",
                        )
                    else -> tr("Permissions and sound check", "Permisos y prueba de sonido")
                },
                warm = missing.isNotEmpty() || status.muted || status.totalSilence,
            ) {
                Icon(Icons.Outlined.ChevronRight, null)
            }
        }
    }
    item {
        Surface(Modifier.fillMaxWidth(), color = colors.surface, shape = Shell) {
            Column {
                Setting(
                    Destination.TOOLS,
                    tr("Reminders, assistant and more", "Recordatorios, asistente y más"),
                    open,
                )
                Setting(
                    Destination.SOUNDS,
                    tr("Tone, vibration and volume", "Tono, vibración y volumen"),
                    open,
                )
                Setting(Destination.FACE, tr("Appearance when ringing", "Aspecto al sonar"), open)
                Setting(
                    Destination.CHALLENGES,
                    tr(
                        "Practice silently and set defaults",
                        "Practica en silencio y elige un reto",
                    ),
                    open,
                )
            }
        }
    }
    item {
        Surface(Modifier.fillMaxWidth(), color = colors.surface, shape = Shell) {
            Column {
                Setting(
                    Destination.BUBBLES,
                    tr("Schedule a short message", "Programa un mensaje breve"),
                    open,
                )
                Setting(
                    Destination.GUIDES,
                    tr("Replay any quick guide", "Repite cualquier guía"),
                    open,
                )
                LanguageSetting(a)
                if (pinned(BuildConfig.SHARING_ORIGIN)) FamilySetting(a)
                Setting(
                    Destination.ABOUT,
                    tr("Privacy policy and group terms", "Privacidad y condiciones de los grupos"),
                    open,
                )
            }
        }
    }
}

@Composable
private fun Setting(page: Destination, summary: String, open: (Destination) -> Unit) {
    SettingsLink(page.icon, page.label, summary, page.art) { open(page) }
}

@Composable
internal fun SettingsLink(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    summary: String,
    art: Artwork? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 17.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (art == null) Icon(icon, null, tint = colors.primary)
        else Illustration(art, Modifier.size(40.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = type.titleMedium, fontWeight = FontWeight.SemiBold)
            Hint(summary)
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = colors.onSurfaceVariant)
    }
}

internal fun LazyListScope.settingsPage(
    page: Destination,
    a: MainActivity,
    view: ViewData,
    device: DeviceStatus,
    open: (Destination) -> Unit,
    guide: (SetupStep) -> Unit,
    previous: Destination,
    back: () -> Unit,
    review: (AlarmIdea) -> Unit,
    manual: () -> Unit,
    agenda: () -> Unit,
    practice: (Task) -> Unit,
) {
    item {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(back) {
                Icon(
                    Icons.AutoMirrored.Outlined.ArrowBack,
                    if (previous == Destination.SETTINGS) tr("Back to settings", "Volver a ajustes")
                    else tr("Back to ", "Volver a ") + previous.label,
                )
            }
            Text(
                page.label,
                Modifier.semantics { heading() },
                style = type.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
        }
    }
    // The backup guide belongs to the enabled state, never to the date form.
    if (page != Destination.BACKUP) guideItem(a, page)
    when (page) {
        Destination.TOOLS -> toolMenu(a, open)
        Destination.ASSISTANT -> item(key = "alarm-assistant") { AlarmAssistant(a, view, review) }
        Destination.BACKUP -> item(key = "backup") { BackupScreen(a, view, open) }
        Destination.GUIDES ->
            item(key = "catalog") { TutorialCatalog(a, open, manual, agenda, practice) }
        Destination.SETUP -> {
            item {
                Action(tr("Run setup guide", "Abrir la guía"), Icons.Outlined.AutoAwesome) {
                    guide(SetupStep.WELCOME)
                }
            }
            item { QuietHours(a) }
            item { SoundTest(a, view, device) }
            if (device.muted) item { VolumeWarning(a, device) }
            item { DeviceAccess(a, device, guide) }
            item { TimeSettings(a, device) }
            item {
                Hint(
                    tr(
                        "Keep the phone on and reopen Alarmoment after a force stop. On Galaxy, keep Alarmoment and Calendar out of deep sleep.",
                        "Mantén encendido el teléfono y vuelve a abrir Alarmoment tras forzar la detención. En Galaxy evita la suspensión profunda de ambas apps.",
                    ),
                )
            }
        }
        Destination.CHALLENGES -> challenges(a, practice)
        Destination.SOUNDS,
        Destination.FACE ->
            item(key = "wake-options") {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    WakeSettings(a, page == Destination.FACE)
                }
            }
        Destination.BUBBLES -> item(key = "bubble-editor") { BubbleSettings(a) }
        Destination.ABOUT -> {
            item {
                Panel {
                    Info(Icons.Outlined.Info, "Alarmoment", BuildConfig.VERSION_NAME)
                    Info(
                        Icons.Outlined.Person,
                        tr("Developer", "Desarrollador"),
                        "Sergio Correa Martinengo",
                    )
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Info(
                            Icons.Outlined.Email,
                            tr("Support and privacy", "Soporte y privacidad"),
                            BuildConfig.SUPPORT_EMAIL.ifBlank { "alarmomentapp@gmail.com" },
                        )
                    }
                    Hint(
                        tr(
                            "Only “Scheduled” means Android accepted the alarm. Calendar changes can take time. Repeating events are checked 45 days ahead.",
                            "Solo «Programada» indica que Android aceptó la alarma. Puede haber retrasos. Las repeticiones se revisan con 45 días de anticipación.",
                        ),
                    )
                    Hint(
                        tr(
                            "Manage sharing and delete your account in Groups → Account. Clearing this phone does not delete your account.",
                            "Gestiona lo que compartes y elimina tu cuenta en Grupos → Cuenta. Borrar los datos del teléfono no elimina tu cuenta.",
                        ),
                    )
                    Privacy(a)
                    Privacy(a, terms = true)
                    if (a.groups().access.allowed) WebDeletion()
                }
            }
        }
        else -> error("Not a settings page")
    }
}

@Composable
private fun DeviceAccess(a: MainActivity, device: DeviceStatus, guide: (SetupStep) -> Unit) {
    Panel {
        Text(
            tr("Phone permissions", "Permisos del teléfono"),
            style = type.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        @Composable
        fun row(title: String, on: Boolean, click: () -> Unit) {
            Row(
                Modifier.fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClick = click),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(title, Modifier.weight(1f))
                Text(
                    if (on) tr("On", "Activo") else tr("Off", "Inactivo"),
                    color = if (on) colors.primary else colors.onSurfaceVariant,
                )
                Icon(Icons.Outlined.ChevronRight, null)
            }
        }
        if (Build.VERSION.SDK_INT >= 31)
            row(tr("Exact alarms", "Alarmas exactas"), device.exact) {
                if (device.exact) a.settings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                else guide(SetupStep.TIMING)
            }
        row(
            tr("Notifications", "Notificaciones"),
            device.notifications && !device.disabledChannel,
        ) {
            if (device.notifications) a.openAlarmChannel() else guide(SetupStep.ALERTS)
        }
        row(tr("Backup sound", "Sonido de respaldo"), device.backup) {
            if (device.notifications) a.openAlarmChannel(BackupAlert.CHANNEL)
            else guide(SetupStep.ALERTS)
        }
        if (Build.VERSION.SDK_INT >= 34)
            row(tr("Lock screen", "Pantalla bloqueada"), device.full) {
                if (device.full) a.settings(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
                else guide(SetupStep.LOCK_SCREEN)
            }
        row(tr("Calendar · optional", "Calendario · opcional"), device.calendar) {
            if (device.calendar) a.settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            else guide(SetupStep.CALENDAR)
        }
        OutlinedButton({ a.settings(Settings.ACTION_SOUND_SETTINGS) }, Modifier.fillMaxWidth()) {
            Text(tr("Sound settings", "Ajustes de sonido"))
        }
    }
}
