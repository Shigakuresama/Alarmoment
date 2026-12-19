package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AlarmOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.ZoneId

/** Compare the next audible second, including a later occurrence of an already armed repeat. */
internal fun List<Alarm>.hasPersonalOverlap(
    at: Long,
    exceptId: String? = null,
    zone: ZoneId = ZoneId.systemDefault(),
): Boolean {
    val second = at / 1000L
    return any { row ->
        when {
            !row.manual ||
                row.state != State.ARMED ||
                row.soundTest ||
                row.awakeRecheck ||
                row.id == exceptId -> false
            row.fire / 1000L == second -> true
            !row.daily || row.fire > at || row.clock.isBlank() -> false
            else -> row.nextLocal(second * 1000L - 1L, zone) / 1000L == second
        }
    }
}

@Composable
internal fun PersonalOverlapNote(alarms: List<Alarm>, at: Long, exceptId: String? = null) {
    val zone = ZoneId.systemDefault()
    val sameTime =
        remember(alarms, at, exceptId, zone) {
            alarms.hasPersonalOverlap(at, exceptId, zone)
        }
    if (!sameTime) return
    Surface(color = colors.tertiaryContainer, shape = MaterialTheme.shapes.medium) {
        Box(Modifier.fillMaxWidth().padding(12.dp)) {
            Info(
                Icons.Outlined.AlarmOn,
                tr("Two alarms at the same time", "Dos alarmas a la misma hora"),
                tr(
                    "Another personal alarm is set for this time. Change the time or keep both.",
                    "Ya tienes una alarma personal a esa hora. Puedes cambiar la hora o conservar las dos.",
                ),
            )
        }
    }
}
