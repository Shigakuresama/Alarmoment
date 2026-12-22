package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class ReceiptText(val title: String, val line: String, val event: String?)

/** Never "Today" or "Tomorrow": the notification can still be on screen after midnight. */
internal fun receiptDate(at: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    DateTimeFormatter.ofPattern(
            if (BridgeLanguage.spanish) "EEE d MMM" else "EEE, MMM d",
            BridgeLanguage.locale,
        )
        .format(Instant.ofEpochMilli(at).atZone(zone))

/**
 * The first alarm's ring time comes first and the batch count right after it, so a one-line
 * notification keeps both. Alarm and event names never appear: it can show on a locked phone.
 */
internal fun receiptText(
    batch: List<Alarm>,
    time: (Long) -> String,
    zone: ZoneId = ZoneId.systemDefault(),
): ReceiptText {
    val a = batch.first()
    fun moment(at: Long) = receiptDate(at, zone) + " · " + time(at)
    val more = if (batch.size > 1) "  ·  +" + (batch.size - 1) else ""
    val early = a.leadSeconds > 0 && a.snoozes == 0 && a.fire != a.start
    return ReceiptText(
        title =
            if (a.snoozes > 0) tr("Alarm snoozed", "Alarma pospuesta")
            else tr("Alarm scheduled", "Alarma programada"),
        line = moment(a.fire) + more + "  ·  " + a.challenge().label() + a.startSuffix(),
        event =
            when {
                !early -> null
                a.manual -> tr("Set for ", "Hora elegida: ") + moment(a.start)
                else -> tr("Event starts ", "El evento empieza: ") + moment(a.start)
            },
    )
}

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
                            a.stamp(row.fire) + " · " + row.statusText(a.engine().options.hourlyWindow()),
                            color = if (row.state == State.ERROR) colors.error else colors.primary,
                        )
                        if (row.leadSeconds > 0 && row.snoozes == 0) Hint(row.leadSummary(a))
                    }
                }
            }
        },
        confirmButton = { PlainButton(close) { Text(tr("Done", "Listo")) } },
    )
}
