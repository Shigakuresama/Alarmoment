package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** What deleting this alarm removes, in its current state. [stamp] and [time] format an instant. */
internal fun Alarm.deleteSummary(
    paused: Boolean,
    awakeCheck: Boolean,
    stamp: (Long) -> String,
    time: (Long) -> String,
): List<String> = buildList {
    val snoozed = active && snoozes > 0
    when {
        snoozed ->
            add(
                tr(
                    "Snoozed. It rings next: ${stamp(fire)}.",
                    "Pospuesta. Próximo aviso: ${stamp(fire)}.",
                ),
            )
        repeats -> add(repeatLabel() + " · " + time(fire))
        paused -> add(time(fire))
        else -> add(tr("Rings once: ${stamp(fire)}.", "Suena una vez: ${stamp(fire)}."))
    }
    if (paused) add(tr("This alarm is paused.", "Esta alarma está en pausa."))
    if (repeats) {
        if (snoozed) add(repeatLabel())
        add(tr("This removes every future ring.", "Se eliminan todos los avisos futuros."))
    }
    if (awakeCheck)
        add(
            tr(
                "Its wake-up check will also be removed.",
                "También se quitará la comprobación posterior a la alarma.",
            ),
        )
}

/** Follows the live alarm while it is open. The engine checks again when Delete is confirmed. */
@Composable
internal fun DeleteAlarmDialog(a: MainActivity, id: String, close: () -> Unit) {
    val view by a.engine().data.collectAsStateWithLifecycle()
    val alarm = view.alarms.find { it.id == id }
    if (alarm == null) {
        LaunchedEffect(id) { close() }
        return
    }
    val lockNow = LocalLockNow.current
    val blocked = alarm.state == State.RINGING || alarm.editsLocked(lockNow)
    val lines =
        alarm.deleteSummary(
            paused = alarm.state == State.PAUSED || alarm.pausedOn(a.wallTime),
            awakeCheck = view.alarms.any { it.id == awakeIdFor(id) && it.active },
            stamp = a::stamp,
            time = { a.time(it) },
        )
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr("Delete alarm?", "¿Eliminar alarma?")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(alarm.title, style = type.titleMedium)
                lines.forEach { Text(it) }
                if (blocked)
                    Text(
                        if (alarm.editsLocked(lockNow)) alarm.lockNote(lockNow)
                        else tr("Stop the alarm first.", "Primero detén la alarma."),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = colors.error,
                    )
            }
        },
        // One full-width button per line, so long labels wrap instead of clipping.
        confirmButton = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val wide = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                MainButton(
                    {
                        a.engine().modify(id, true) {
                            a.say(
                                tr(
                                    "Not deleted. The alarm is ringing or locked.",
                                    "No se eliminó. La alarma está sonando o bloqueada.",
                                ),
                            )
                        }
                        close()
                    },
                    wide,
                    enabled = !blocked,
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = colors.error,
                            contentColor = colors.onError,
                        ),
                ) {
                    Text(tr("Delete alarm", "Eliminar alarma"), textAlign = TextAlign.Center)
                }
                PlainButton(close, wide) {
                    Text(tr("Keep alarm", "Conservar alarma"), textAlign = TextAlign.Center)
                }
            }
        },
    )
}
