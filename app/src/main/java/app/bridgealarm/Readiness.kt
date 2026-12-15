package app.bridgealarm

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.*
import android.media.AudioManager
import android.os.*
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier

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
)

fun MainActivity.readDeviceStatus() =
    DeviceStatus(
        has(android.Manifest.permission.READ_CALENDAR),
        getSystemService(NotificationManager::class.java).areNotificationsEnabled(),
        channelOff(),
        exact(),
        full(),
        getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM) == 0,
        Settings.Global.getInt(contentResolver, Settings.Global.AUTO_TIME_ZONE, 0) == 1,
        java.time.ZoneId.systemDefault().id,
        BackgroundAccess(
            saver = getSystemService(PowerManager::class.java).isPowerSaveMode,
            restricted = getSystemService(ActivityManager::class.java).isBackgroundRestricted,
            exempt =
                getSystemService(PowerManager::class.java)
                    .isIgnoringBatteryOptimizations(packageName),
        ),
    )

private fun MainActivity.channelOff() =
    getSystemService(NotificationManager::class.java)
        .getNotificationChannel("wake")
        ?.importance
        ?.let { it < NotificationManager.IMPORTANCE_HIGH } == true

fun MainActivity.openAlarmChannel() {
    runCatching {
        startActivity(
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, "wake"),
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

@Composable
fun Readiness(a: MainActivity, device: DeviceStatus) {
    Panel {
        val on = tr("On", "Activo")
        val off = tr("Off", "Inactivo")
        val notify = device.notifications
        Info(
            Icons.Outlined.NotificationsActive,
            tr("Alarm permissions", "Permisos de alarma"),
            tr("Tap a permission to review it.", "Toca un permiso para revisarlo."),
        )
        fun status(value: Boolean) = if (value) on else off
        TextButton({ a.openAlarmChannel() }, Modifier.fillMaxWidth()) {
            Text(tr("Alerts", "Avisos") + " · " + status(notify && !device.disabledChannel))
        }
        if (Build.VERSION.SDK_INT >= 31)
            TextButton(
                { a.settings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM) },
                Modifier.fillMaxWidth(),
            ) {
                Text(tr("Exact alarms", "Alarmas exactas") + " · " + status(device.exact))
            }
        if (Build.VERSION.SDK_INT >= 34)
            TextButton(
                { a.settings(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT) },
                Modifier.fillMaxWidth(),
            ) {
                Text(tr("Full screen", "Pantalla completa") + " · " + status(device.full))
            }
        if (Build.VERSION.SDK_INT >= 33)
            OutlinedButton(
                { a.settings(Settings.ACTION_APP_LOCALE_SETTINGS) },
                Modifier.fillMaxWidth(),
            ) {
                Text(tr("Language · English / Español", "Idioma · English / Español"))
            }
    }
    VolumeWarning(a, device)
}
