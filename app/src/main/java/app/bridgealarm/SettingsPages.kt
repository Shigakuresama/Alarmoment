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
    item { PageHeading(a, Destination.SETTINGS) }
    guideItem(a, Destination.SETTINGS)
    item {
        val missing = SetupStep.outstanding(status)
        Panel(Modifier.clickable(role = Role.Button) { open(Destination.SETUP) }) {
            Info(
                if (missing.isEmpty() && !status.muted && !status.totalSilence)
                    Artwork.DONE
                else Artwork.GEAR,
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
    // Each page has exactly one home in Settings. Bubble reminders have their own tab.
    item(key = "ringing-heading") { Section(tr("Ringing & challenges", "Al sonar y retos")) }
    item(key = "ringing") {
        SettingsGroup {
            Setting(
                Destination.SOUNDS,
                tr("Volume, vibration and snooze", "Volumen, vibración y posponer"),
                open,
            )
            Setting(
                Destination.FACE,
                tr("Background and full-screen preview", "Fondo y vista previa a pantalla completa"),
                open,
            )
            Setting(
                Destination.CHALLENGES,
                tr("Pick or practice challenges quietly", "Elige o practica retos sin sonido"),
                open,
            )
            if (BuildConfig.STRICT_DEVICE_GUARD) AccountabilityGuardSettings(a)
            else AdbReliabilityPanel(a)
        }
    }
    item(key = "assistant-heading") { Section(tr("Assistant & backup", "Asistente y copia")) }
    item(key = "assistant") {
        SettingsGroup {
            Setting(
                Destination.ASSISTANT,
                tr("Plan an alarm in your own words", "Escribe la alarma que necesitas"),
                open,
            )
            Setting(
                Destination.BACKUP,
                tr("Encrypted backup for adults", "Copia cifrada para adultos"),
                open,
            )
        }
    }
    item(key = "preferences-heading") { Section(tr("Preferences", "Preferencias")) }
    item(key = "preferences") {
        SettingsGroup {
            LanguageSetting(a)
            AppearanceSetting(a)
            if (pinned(BuildConfig.SHARING_ORIGIN)) FamilySetting(a)
        }
    }
    item(key = "help-heading") { Section(tr("Help & legal", "Ayuda y legal")) }
    item(key = "help") {
        SettingsGroup {
            Setting(
                Destination.TIPS,
                tr(
                    "Ideas like alarms from Gemini calendar events",
                    "Ideas como alarmas desde citas creadas con Gemini",
                ),
                open,
            )
            Setting(
                Destination.GUIDES,
                tr("Replay any quick guide", "Repite cualquier guía"),
                open,
            )
            Setting(
                Destination.ABOUT,
                tr("Privacy policy and group terms", "Privacidad y condiciones de los grupos"),
                open,
            )
        }
    }
    item(key = "opening-tips") { TipSetting(a.tips) }
}

@Composable
private fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), color = colors.surface, shape = Shell) {
        Column(content = content)
    }
}

/** The Bubbles tab: the reminder list, its own quick guide and an empty state. */
internal fun LazyListScope.bubbleReminders(a: MainActivity) {
    item(key = "bubbles-heading") { PageHeading(a, Destination.BUBBLES) }
    guideItem(a, Destination.BUBBLES)
    item(key = "bubble-editor") { BubbleSettings(a) }
}

@Composable
internal fun Setting(page: Destination, summary: String, open: (Destination) -> Unit) {
    SettingsLink(page.art, page.label, summary) { open(page) }
}

@Composable
internal fun SettingsLink(art: Artwork, label: String, summary: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 17.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Illustration(art, Modifier.size(43.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            WholeWords(label, style = type.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(summary, style = type.bodySmall, color = colors.onSurfaceVariant)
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
    assistant: @Composable () -> Unit,
    manual: () -> Unit,
    calendar: (CalendarView) -> Unit,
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
            WholeWords(
                page.label,
                Modifier.weight(1f).semantics { heading() },
                style = type.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            HelpButton(a, page)
        }
    }
    // The backup guide belongs to the enabled state, never to the date form.
    if (page != Destination.BACKUP) guideItem(a, page)
    when (page) {
        Destination.ASSISTANT -> item(key = "alarm-assistant") { assistant() }
        Destination.BACKUP -> item(key = "backup") { BackupScreen(a, view, open) }
        Destination.GUIDES -> {
            item(key = "catalog") { TutorialCatalog(
                a,
                open,
                manual,
                calendar,
                practice,
            ) }
            // An optional check for people who create events by voice. It never sets alarms itself.
            val hidden = a.engine().prefs.getStringSet(HIDDEN_CALENDARS, emptySet()).orEmpty()
            val visible = view.calendarDisplay(hidden)
            if (device.calendar && view.calendarReady && visible.sources.isNotEmpty()) {
                item(key = "voice-check-heading") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Section(
                            tr(
                                "Optional · Voice assistant check",
                                "Opcional · Comprobar el asistente de voz",
                            ),
                        )
                        Hint(
                            tr(
                                "Created an event with Gemini? Check that this phone found it and set its alarm.",
                                "¿Creaste una cita con Gemini? Comprueba que el teléfono la encontró y programó su alarma.",
                            ),
                        )
                    }
                }
                item(key = "calendar-check") { CalendarCheck(a, visible, device.exact) }
            }
        }
        Destination.SETUP -> {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Action(tr("Run setup guide", "Abrir la guía"), Artwork.NAP) {
                        guide(SetupStep.WELCOME)
                    }
                    Hint(
                        tr(
                            "Replay the introduction and check alarm permissions.",
                            "Vuelve a ver la introducción y revisa los permisos de alarma.",
                        ),
                    )
                }
            }
            item { AlarmDisplaySettings(a, device) }
            item { QuietHours(a) }
            item { SoundTest(a, view, device) }
            if (device.muted && !soundTestWarnsVolume(view, device))
                item { VolumeWarning(a, device) }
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
        Destination.CHALLENGES ->
            item(key = "challenge-library") { ChallengeLibrary(a, view, practice) }
        Destination.SOUNDS,
        Destination.FACE ->
            item(key = "wake-options") {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    WakeSettings(a, page == Destination.FACE)
                }
            }
        Destination.ABOUT -> aboutAlarmoment(a)
        Destination.TIPS -> tipsPage(a.tipsTopic, open, manual, calendar)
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
                // With large text the answer goes below the question instead of cutting its words.
                FlowRow(
                    Modifier.weight(1f),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    WholeWords(title, Modifier.padding(end = 10.dp))
                    Text(
                        if (on) tr("On", "Activo") else tr("Off", "Inactivo"),
                        color = if (on) colors.primary else colors.onSurfaceVariant,
                    )
                }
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
        // Shows Android's actual grant, not only the in-app choice.
        if (AlarmDisplay.available)
            row(overAppsLabel, device.overAppsGranted) {
                a.settings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
            }
        row(tr("Calendar · optional", "Calendario · opcional"), device.calendar) {
            if (device.calendar) a.settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            else guide(SetupStep.CALENDAR)
        }
        SoftButton({ a.settings(Settings.ACTION_SOUND_SETTINGS) }, Modifier.fillMaxWidth()) {
            Text(tr("Sound settings", "Ajustes de sonido"))
        }
    }
}
