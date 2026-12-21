package app.bridgealarm

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect

/** Recheck Android after returning. Never tell the user a snooze is safe until it is armed. */
@Composable
internal fun SnoozeAction(alarm: Alarm, options: WakeOptions) {
    val remaining = options.limit - alarm.snoozes
    if (alarm.soundTest || remaining <= 0 || options.minutes <= 0) return
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(context.exact()) }
    var retry by remember { mutableStateOf(false) }
    LifecycleResumeEffect(context) {
        allowed = context.exact()
        onPauseOrDispose {}
    }
    if (allowed) {
        OutlinedButton(
            {
                retry = false
                context.engine().snooze(alarm.id) {
                    allowed = context.exact()
                    retry = true
                }
            },
            Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) {
            val action =
                if (alarm.shared) tr("Snooze mine", "Posponer la mía") else tr("Snooze", "Posponer")
            Text("$action · " + options.minutes + " min  ($remaining)")
        }
    }
    val issue =
        when {
            !alarm.task.isChallenge && (!allowed || retry) -> tr("Can’t snooze. Use Stop.", "No se puede posponer. Usa Detener.")
            !allowed ->
                tr(
                    "Snooze needs the Alarms & reminders permission. Solve the challenge to stop.",
                    "Para posponer necesitas el permiso de Alarmas y recordatorios. Resuelve el reto para apagar la alarma.",
                )
            retry ->
                tr("Could not snooze. Solve to stop.", "No se pudo posponer. Resuelve el reto.")
            else -> null
        }
    if (issue != null)
        Text(issue, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = colors.error)
}
