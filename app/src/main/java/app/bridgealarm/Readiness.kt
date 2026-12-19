package app.bridgealarm

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.*
import android.os.*
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

// A value snapshot ensures a permission result changes the arguments of the lazy
// list content. Reading system services in a skippable composable can leave a stale CTA.
data class DeviceStatus(
    val calendar: Boolean,
    val notifications: Boolean,
    val disabledChannel: Boolean,
    val exact: Boolean,
    val full: Boolean,
    val muted: Boolean,
    val automaticZone: Boolean,
    val zone: String,
    val background: BackgroundAccess,
    val backup: Boolean = true,
    val totalSilence: Boolean = false,
    /** Android hasn't allowed Display over other apps, and the person hasn't turned it off. */
    val overAppsWanted: Boolean = false,
    val overAppsGranted: Boolean = false,
) {
    // A scheduled time and an alarm that can take over the lock screen are separate facts.
    // Backup audio is optional for presenting the challenge.
    internal val screenStep: SetupStep?
        get() =
            when {
                !notifications || disabledChannel -> SetupStep.ALERTS
                !full -> SetupStep.LOCK_SCREEN
                else -> null
            }

    val canShowAlarmScreen
        get() = screenStep == null

    /** Alarm alerts can be posted; opening over other apps needs no lock-screen access. */
    val canAlert
        get() = notifications && !disabledChannel

    internal val groupAlarmStep: SetupStep?
        get() = if (!exact) SetupStep.TIMING else screenStep
}

/** Problems Home doesn't already explain elsewhere, most serious first. */
internal enum class RingRisk {
    ALERTS,
    LOCK_SCREEN,
    BACKGROUND,
}

internal fun DeviceStatus.ringRisk(linked: Boolean): RingRisk? =
    when (screenStep) {
        SetupStep.ALERTS -> RingRisk.ALERTS
        SetupStep.LOCK_SCREEN -> RingRisk.LOCK_SCREEN
        else -> if (background.warnOnHome(linked)) RingRisk.BACKGROUND else null
    }

fun MainActivity.readDeviceStatus() =
    DeviceStatus(
        has(android.Manifest.permission.READ_CALENDAR),
        getSystemService(NotificationManager::class.java).areNotificationsEnabled(),
        channelOff(),
        exact(),
        full(),
        alarmLevel.level.muted,
        Settings.Global.getInt(contentResolver, Settings.Global.AUTO_TIME_ZONE, 0) == 1,
        java.time.ZoneId.systemDefault().id,
        BackgroundAccess(
            saver = getSystemService(PowerManager::class.java).isPowerSaveMode,
            restricted = getSystemService(ActivityManager::class.java).isBackgroundRestricted,
            exempt =
                getSystemService(PowerManager::class.java)
                    .isIgnoringBatteryOptimizations(packageName),
        ),
        backup = BackupAlert.enabled(this),
        totalSilence =
            getSystemService(NotificationManager::class.java).currentInterruptionFilter ==
                NotificationManager.INTERRUPTION_FILTER_NONE,
        overAppsWanted = AlarmDisplay.wanted(this),
        overAppsGranted = AlarmDisplay.granted(this),
    )

internal fun Context.channelOff() =
    getSystemService(NotificationManager::class.java)
        .getNotificationChannel("wake")
        ?.importance
        ?.let { it < NotificationManager.IMPORTANCE_HIGH } == true

fun MainActivity.openAlarmChannel(channel: String = "wake") {
    runCatching {
        startActivity(
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, channel),
        )
    }
        .onFailure { settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS) }
}

@Composable
fun VolumeWarning(a: MainActivity, device: DeviceStatus) {
    if (device.muted) {
        Panel {
            Info(
                Icons.AutoMirrored.Outlined.VolumeOff,
                tr("Alarm volume is off", "Volumen de alarma apagado"),
                tr("Raise it so you can hear your alarm.", "Súbelo para escuchar la alarma."),
                true,
            )
            OutlinedButton({ a.settings(Settings.ACTION_SOUND_SETTINGS) }) {
                Text(tr("Adjust volume", "Ajustar volumen"))
            }
        }
    }
}

/** One banner and one fix. Lock-screen access is about the locked phone, never the over-apps takeover. */
@Composable
internal fun RingRiskBanner(a: MainActivity, risk: RingRisk, device: DeviceStatus) {
    val access =
        when (risk) {
            RingRisk.ALERTS -> SetupStep.ALERTS.access(device)
            RingRisk.LOCK_SCREEN -> SetupStep.LOCK_SCREEN.access(device)
            RingRisk.BACKGROUND -> null
        }
    val reason =
        when (risk) {
            RingRisk.ALERTS ->
                if (!device.notifications)
                    tr(
                        "Notifications are off, so the alarm can’t show its challenge.",
                        "Las notificaciones están desactivadas y la alarma no podrá mostrar el reto.",
                    )
                else
                    tr(
                        "Alarm alerts are turned off for Alarmoment.",
                        "Los avisos de alarma de Alarmoment están desactivados.",
                    )
            RingRisk.LOCK_SCREEN ->
                tr(
                    "With the phone locked, the alarm may sound without lighting up the screen.",
                    "Con el teléfono bloqueado, la alarma puede sonar sin encender la pantalla.",
                )
            RingRisk.BACKGROUND ->
                if (device.background.restricted)
                    tr(
                        "Android restricts Alarmoment in the background.",
                        "Android limita Alarmoment en segundo plano.",
                    )
                else
                    tr(
                        "Battery saver may delay calendar changes.",
                        "El ahorro de batería puede retrasar los cambios del calendario.",
                    )
        }
    Surface(color = colors.tertiaryContainer, shape = Shell) {
        // Announce the reason too, and again whenever it changes to a different problem.
        Column(
            Modifier.fillMaxWidth()
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Outlined.NotificationImportant, null)
                Text(
                    tr(
                        "Your next alarm may not ring as expected",
                        "Puede que tu próxima alarma no suene como esperas",
                    ),
                    Modifier.weight(1f),
                    style = type.titleMedium,
                )
            }
            Text(reason, style = type.bodyMedium)
            TextButton({
                if (access != null) access.request(a) else a.openBatterySettings(device.background)
            }) {
                Text(access?.action ?: device.background.batterySettingsLabel())
            }
        }
    }
}
