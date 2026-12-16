package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// The notification carries IDs only. Never restore a title, timestamp or state from an Intent.
internal fun currentReceipt(ids: List<String>, alarms: List<Alarm>): List<Alarm> {
    val current = alarms.associateBy { it.id }
    return ids.distinct().mapNotNull(current::get).sortedBy { it.fire }
}

@Composable
internal fun ScheduleReceipt(
    a: MainActivity,
    ids: List<String>,
    view: ViewData,
    close: () -> Unit,
) {
    val rows = currentReceipt(ids, view.alarms)
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr("Current alarm status", "Estado actual de las alarmas")) },
        text = {
            LazyColumn(
                Modifier.heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (ids.size != rows.size)
                    item {
                        Hint(
                            tr(
                                "An alarm in this notification was removed.",
                                "Una alarma de este aviso se eliminó.",
                            ),
                        )
                    }
                items(rows, key = { it.id }) { row ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(row.title, style = type.titleMedium)
                        Text(
                            a.stamp(row.fire) + " · " + row.statusText(),
                            color = if (row.state == State.ERROR) colors.error else colors.primary,
                        )
                        if (row.leadSeconds > 0 && row.snoozes == 0) Hint(row.leadSummary(a))
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text(tr("Done", "Listo")) } },
    )
}
