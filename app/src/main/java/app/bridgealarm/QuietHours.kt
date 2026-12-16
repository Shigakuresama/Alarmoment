package app.bridgealarm

import android.app.NotificationManager
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier

/** System modes belong to the person using the phone. Never turn on DND or edit their rules. */
internal fun MainActivity.openQuietHours() {
    // Android's own settings and some vendor builds expose the mode panel directly.
    for (action in
        listOf(
            "android.settings.ZEN_MODE_SETTINGS",
            Settings.ACTION_SOUND_SETTINGS,
            Settings.ACTION_SETTINGS,
        )) {
        if (runCatching { startActivity(Intent(action)) }.isSuccess) return
    }
}

@Composable
internal fun QuietHours(a: MainActivity) {
    val mode =
        remember(a.tick) {
            runCatching {
                a.getSystemService(NotificationManager::class.java).currentInterruptionFilter
            }
                .getOrNull()
        }
    val message =
        when (mode) {
            NotificationManager.INTERRUPTION_FILTER_ALL -> tr("Currently off", "Desactivado ahora")
            NotificationManager.INTERRUPTION_FILTER_NONE ->
                tr("Total silence can mute alarms", "El silencio total puede silenciar alarmas")
            NotificationManager.INTERRUPTION_FILTER_ALARMS -> tr("Alarms only", "Solo alarmas")
            NotificationManager.INTERRUPTION_FILTER_PRIORITY ->
                tr(
                    "On · Check which sounds can interrupt",
                    "Activado · Revisa qué sonidos se permiten",
                )
            else -> tr("Optional", "Opcional")
        }
    Panel {
        Info(
            Icons.Outlined.Bedtime,
            tr("Do Not Disturb", "No molestar"),
            message,
            warm = mode == NotificationManager.INTERRUPTION_FILTER_NONE,
        )
        Hint(
            tr(
                "Alarms have their own volume, even when calls are silent. In Do Not Disturb or Bedtime, allow Alarms in the sound filters. Then test with that mode on.",
                "Las alarmas tienen su propio volumen, incluso con el timbre en silencio. En No molestar o Descanso, permite las alarmas en los filtros de sonido. Prueba con ese modo activo.",
            ),
        )
        OutlinedButton({ a.openQuietHours() }, Modifier.fillMaxWidth()) {
            Text(tr("Open Do Not Disturb", "Abrir No molestar"))
        }
    }
}
