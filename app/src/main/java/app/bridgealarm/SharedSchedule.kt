package app.bridgealarm

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

internal data class UpcomingAlert(val event: SharedTime, val fire: Long)

// A first sync after the requested lead falls back to the event. An already delivered
// early warning must never be advertised a second time. Only this phone's receipt counts.
internal fun AlarmGroup.upcoming(me: String, now: Long): List<UpcomingAlert> {
    val mine = receipts.filter { it.name == me }.associateBy { it.event }
    return events
        .mapNotNull { event ->
            val receipt = mine[event.id]
            val fire =
                when {
                    receipt?.state in setOf("stopped", "ringing") -> return@mapNotNull null
                    receipt?.state == "snoozed" -> receipt.at
                    receipt?.revision == event.revision && receipt.state == "missed" ->
                        return@mapNotNull null
                    receipt?.revision == event.revision &&
                        receipt.state in setOf("armed", "personal") -> receipt.at
                    event.at <= now -> return@mapNotNull null
                    else -> CalendarTiming.alertAt(event.at, event.lead * 60, now)
                }
            if (fire > now) UpcomingAlert(event, fire) else null
        }
        .sortedWith(compareBy({ it.fire }, { it.event.at }, { it.event.id }))
}

@Composable
internal fun SharedTimeLabel(a: MainActivity, alert: UpcomingAlert) {
    val e = alert.event
    Text(a.stamp(alert.fire) + " · " + e.caption(), style = type.titleMedium)
    if (e.lead > 0 || e.at != alert.fire) {
        Hint(
            if (e.lead > 0 && alert.fire == e.at)
                tr(
                    "At event start · Early reminder missed",
                    "Al empezar · Ya pasó el aviso anticipado",
                )
            else tr("Event starts", "La cita comienza") + " · " + a.stamp(e.at),
        )
    }
}
