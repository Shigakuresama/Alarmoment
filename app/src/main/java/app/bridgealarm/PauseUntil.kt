package app.bridgealarm

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The latest date a repeating alarm can be paused until, counted from today. */
internal const val MAX_PAUSE_DAYS = 60L

/** Days a new pause proposes first: a week away, inside the allowed range. */
internal const val DEFAULT_PAUSE_DAYS = 7L

/** Repeating personal alarms only. Calendar, group, test and wake-check rows have owners. */
internal val Alarm.pausable: Boolean
    get() = manual && !shared && !soundTest && !awakeRecheck && repeats && clock.isNotBlank()

/**
 * The local date of the repeat that would ring next without a pause, counting an advance and a
 * skipped date. Null for rows without a repeating clock.
 */
internal fun Alarm.unpausedDay(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
    if (!repeats || clock.isBlank()) return null
    return ((copy(pausedUntil = 0L).nextRing(now, zone = zone) ?: return null) + advanceMillis).localDay(zone)
}

/**
 * True while the pause is holding back a repeat: an enabled alarm whose next ordinary repeat, as
 * its advance counts it, falls before the resume date. The resume date itself rings normally, and
 * a pause with nothing left to hold back reads as not paused, so Skip stays available.
 */
internal fun Alarm.pausedOn(now: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean {
    if (!active || pausedUntil == 0L) return false
    val next = unpausedDay(now, zone) ?: return false
    return next < pausedUntil
}

/**
 * Dates [this] alarm can be paused until: after its next ordinary repeat (so the pause always
 * holds back at least one), from tomorrow through [MAX_PAUSE_DAYS] days from today.
 */
internal fun Alarm.pauseDays(now: Long, zone: ZoneId = ZoneId.systemDefault()): LongRange {
    val today = now.localDay(zone)
    val next = unpausedDay(now, zone) ?: return LongRange.EMPTY
    return maxOf(today + 1, next + 1)..(today + MAX_PAUSE_DAYS)
}

/**
 * Keep the alarm in the list and armed for the first repeat on or after [day]. The date is always
 * after the next ordinary repeat, so a skipped date falls inside the pause and is cleared with it.
 * Snoozed or ringing alarms finish their current round first.
 */
internal fun Alarm.pauseUntil(day: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): Alarm? {
    if (!pausable || !active || snoozes != 0 || day !in pauseDays(now, zone)) return null
    val edited = copy(pausedUntil = day, skippedDay = 0L)
    return edited.rearmedAt(edited.nextRing(now, zone = zone) ?: return null).copy(detected = now)
}

/** Switching off supersedes a dated pause, so nothing reads "Paused until" while it is off. */
internal fun Alarm.switchedOff() = copy(state = State.PAUSED, armed = 0, pausedUntil = 0L)

/** Clear the pause. An enabled alarm is re-armed for its next ordinary repeat. */
internal fun Alarm.resumeNow(now: Long, zone: ZoneId = ZoneId.systemDefault()): Alarm? {
    if (!manual || pausedUntil == 0L || state == State.RINGING) return null
    val edited = copy(pausedUntil = 0L)
    if (!active || snoozes != 0) return edited
    return edited.rearmedAt(edited.nextRing(now, zone = zone) ?: return null).copy(detected = now)
}

internal fun pauseDateLabel(day: Long): String =
    LocalDate.ofEpochDay(day)
        .format(DateTimeFormatter.ofPattern("EEE d MMM", BridgeLanguage.locale))

internal fun pausedLabel(day: Long) =
    tr("Paused until ", "Pausada hasta ") + pauseDateLabel(day)

/** Opens Android's date picker limited to [Alarm.pauseDays]. */
internal fun MainActivity.choosePauseDate(alarm: Alarm) {
    val now = System.currentTimeMillis()
    val range = alarm.pauseDays(now)
    if (range.isEmpty()) return
    val proposed =
        alarm.pausedUntil.takeIf { it in range }
            ?: (now.localDay() + DEFAULT_PAUSE_DAYS).coerceIn(range.first, range.last)
    val start = LocalDate.ofEpochDay(proposed)
    val zone = ZoneId.systemDefault()
    DatePickerDialog(
            this,
            { _, y, m, d -> engine().pauseUntil(alarm.id, LocalDate.of(y, m + 1, d).toEpochDay()) },
            start.year,
            start.monthValue - 1,
            start.dayOfMonth,
        )
        .apply {
            setTitle(tr("Pause until…", "Pausar hasta…"))
            datePicker.minDate =
                LocalDate.ofEpochDay(range.first).atStartOfDay(zone).toInstant().toEpochMilli()
            datePicker.maxDate =
                LocalDate.ofEpochDay(range.last).atStartOfDay(zone).toInstant().toEpochMilli()
        }
        .show()
}

/** "Paused until Mon 22 Dec" with Resume now, shown on the row itself so nobody misses it. */
@Composable
internal fun PausedNote(a: MainActivity, alarm: Alarm) {
    if (!alarm.manual || !alarm.pausedOn(a.wallTime)) return
    Surface(color = colors.secondaryContainer, shape = Shell) {
        FlowRow(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(
                Modifier.align(Alignment.CenterVertically).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Outlined.EventBusy,
                    null,
                    Modifier.size(20.dp),
                    tint = colors.onSecondaryContainer,
                )
                // Static row state: no live region, or TalkBack would announce every paused row.
                Text(
                    pausedLabel(alarm.pausedUntil),
                    style = type.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSecondaryContainer,
                )
            }
            TextButton(
                { a.engine().resumeNow(alarm.id) },
                Modifier.align(Alignment.CenterVertically).heightIn(min = 48.dp),
            ) {
                Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("Resume now", "Reanudar ahora"))
            }
        }
    }
}
