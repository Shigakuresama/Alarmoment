package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private const val SHOWN_INCIDENTS = 3

/** Only what the phone verified. It never guesses at a cause. [time] is the ring time. */
internal fun DeliveryRecord.facts(time: String): List<String> = buildList {
    if (firedAt == 0L) {
        add(
            tr(
                "We couldn’t confirm that your $time alarm started",
                "No pudimos confirmar que tu alarma de $time empezara",
            ),
        )
        return@buildList
    }
    if (audioFailed) {
        add(
            tr(
                "Alarm audio couldn’t start for your $time alarm",
                "No se pudo iniciar el sonido de tu alarma de $time",
            ),
        )
        if (backupAlertPosted)
            add(tr("A backup alert was posted.", "Se publicó un aviso de respaldo."))
    }
    if (displayOutcome == AlarmDisplay.Outcome.BLOCKED.name)
        add(
            tr(
                "Your $time alarm didn’t open full screen",
                "Tu alarma de $time no se abrió a pantalla completa",
            ),
        )
}

/** Where that alarm is now. */
internal fun deliveryDisposition(alarm: Alarm?, stamp: (Long) -> String): String =
    when {
        alarm == null -> tr("No longer on this phone", "Ya no está en este teléfono")
        alarm.state == State.PAUSED -> tr("Paused", "En pausa")
        alarm.state == State.ARMED ->
            tr("Next ring: ", "Próximo aviso: ") + stamp(alarm.fire)
        alarm.state == State.DONE || alarm.state == State.MISSED ->
            tr("Now in Recent", "Ahora en Recientes")
        else -> alarm.state.label()
    }

/** Shown inside the app only, never as a notification. It stays until dismissed or a week passes. */
@Composable
internal fun DeliverySummary(
    a: MainActivity,
    incidents: List<DeliveryRecord>,
    alarms: List<Alarm>,
    checkSound: () -> Unit,
    display: () -> Unit,
) {
    val recent = incidents.sortedByDescending { it.fire }
    Panel {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.History, null, tint = colors.primary)
            Text(
                if (recent.size == 1) tr("Check a recent alarm", "Revisa una alarma reciente")
                else tr("Check recent alarms", "Revisa tus alarmas recientes"),
                Modifier.weight(1f).semantics { heading() },
                style = type.titleMedium,
            )
        }
        for (record in recent.take(SHOWN_INCIDENTS)) {
            Column(
                Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                record.facts(a.time(record.fire)).forEachIndexed { index, fact ->
                    if (index == 0)
                        Text(fact, style = type.bodyLarge, fontWeight = FontWeight.SemiBold)
                    else Text(fact, style = type.bodyMedium)
                }
                val now = deliveryDisposition(alarms.find { it.id == record.alarmId }, a::stamp)
                Hint(day(record.fire) + " · " + now)
            }
        }
        val more = recent.size - SHOWN_INCIDENTS
        if (more > 0) Hint(tr("+$more more", "+$more más"))
        val wide = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        OutlinedButton(checkSound, wide) { Text(tr("Check sound", "Revisar sonido")) }
        if (recent.any { it.displayOutcome == AlarmDisplay.Outcome.BLOCKED.name })
            OutlinedButton(display, wide) {
                Text(tr("Alarm display settings", "Ajustes de pantalla de alarma"))
            }
        TextButton({ a.engine().dismissIncidents() }, wide) {
            Text(tr("Dismiss", "Descartar"))
        }
    }
}
