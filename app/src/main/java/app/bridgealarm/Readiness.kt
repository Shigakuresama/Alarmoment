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
