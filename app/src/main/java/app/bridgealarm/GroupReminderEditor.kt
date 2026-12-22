package app.bridgealarm

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The other members keep the organizer's time. The next occurrence follows it again. */
@Composable
internal fun GroupReminderEditor(a: MainActivity, row: Alarm) {
    val service = a.groups()
    val mode by service.access.mode.collectAsStateWithLifecycle()
    val state by service.state.collectAsStateWithLifecycle()
    if (!mode.connected) return
    val view = state.view ?: return
    val event = view.groupOccurrence(row, a.wallTime) ?: return
    a.RefreshDraftAt(row.fire)
    val group = view.group(row.source.removePrefix("group:")) ?: return
    var saved by remember(row.id) { mutableStateOf<Boolean?>(null) }
    var busy by remember(row.id) { mutableStateOf(false) }
    key(row.id, row.start, row.slot, row.fire, row.leadSeconds, row.custom) {
        var expanded by rememberSaveable { mutableStateOf(false) }
        var seconds by rememberSaveable { mutableIntStateOf(row.leadSeconds) }
        val shared = event.lead * 60
        val following = seconds == shared
        val calculated = event.at - seconds * 1000L
        fun tooLate(advance: Int) = advance != shared && event.at - advance * 1000L <= a.wallTime
        val past = tooLate(seconds)
        val lateMessage =
            tr(
                "That alert time has passed. Choose a shorter advance.",
                "Ya pasó esa hora. Elige un aviso con menos anticipación.",
            )
        val next = CalendarTiming.alertAt(event.at, seconds, a.wallTime)
        SoftButton(
            {
                expanded = !expanded
                seconds = row.leadSeconds
                saved = null
            },
            Modifier.fillMaxWidth(),
            enabled = !busy,
        ) {
            Icon(Icons.Outlined.Alarm, null, Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                if (expanded) tr("Cancel changes", "Cancelar cambios")
                else tr("Adjust on this phone", "Ajustar en este teléfono"),
            )
        }
        AnimatedVisibility(expanded) {
            a.RefreshDraftAt(calculated)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("This occurrence only", "Solo esta vez"), style = type.titleMedium)
                Hint(tr("Group time · ", "Hora del grupo · ") + a.stamp(event.at))
                if (shared > 0)
                    Hint(tr("Group reminder · ", "Aviso del grupo · ") + earlyLabel(shared))
                AdvancePicker(
                    seconds,
                    preview = { if (tooLate(it)) lateMessage else a.eventPreview(event.at, it) },
                ) {
                    seconds = it
                }
                if (past) Text(lateMessage, color = colors.error)
                else
                    Text(
                        tr("This phone · ", "Este teléfono · ") + a.stamp(next),
                        style = type.titleMedium,
                        color = colors.primary,
                    )
                if (following && calculated <= a.wallTime)
                    Hint(
                        tr(
                            "The group reminder has passed. This phone will ring at the event start.",
                            "El aviso del grupo ya pasó. Este teléfono sonará al empezar la cita.",
                        ),
                    )
                Hint(
                    when {
                        group.organizerView ->
                            tr(
                                "Members can see your scheduled time after syncing. Their alarms stay the same.",
                                "Los integrantes podrán ver tu hora al sincronizar. Sus alarmas conservarán el horario.",
                            )
                        group.team ->
                            tr(
                                "The organizer can see your scheduled time after syncing. Other alarms stay the same.",
                                "Quien organiza podrá ver tu hora al sincronizar. Las demás alarmas conservarán el horario.",
                            )
                        else ->
                            tr(
                                "Your partner can see your time after syncing. Their alarm stays the same.",
                                "La otra persona podrá ver tu hora al sincronizar. Su alarma conservará el horario.",
                            )
                    },
                )
                if (row.custom && !following)
                    TextButton({ seconds = shared }, enabled = !busy) {
                        Text(
                            if (shared == 0) tr("Use group time", "Usar hora del grupo")
                            else tr("Use group reminder", "Usar aviso del grupo"),
                        )
                    }
                MainButton(
                    {
                        busy = true
                        a.engine().editGroupReminder(row, seconds.takeUnless { following }) { ok ->
                            busy = false
                            saved = ok
                            if (ok) expanded = false
                        }
                    },
                    Modifier.fillMaxWidth(),
                    enabled =
                        !busy && !past && (row.leadSeconds != seconds || (following && row.custom)),
                ) {
                    Text(tr("Apply on this phone", "Aplicar en este teléfono"))
                }
            }
        }
    }
    saved?.let { ok ->
        Text(
            if (ok) tr("Saved for this phone only.", "Guardado solo en este teléfono.")
            else
                tr(
                    "The alarm changed. Check the latest time.",
                    "La alarma cambió. Revisa el horario actual.",
                ),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = type.bodyMedium,
            color = if (ok) colors.primary else colors.error,
        )
    }
}
