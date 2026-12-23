package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId

/** The +15 min, +30 min and +1 h shortcuts in a new alarm. */
internal val QUICK_MINUTES = listOf(15, 30, 60)

/**
 * A one-time alarm's clock and date, as the editor stores them. [notBefore] is the exact instant
 * asked for: when clocks fall back it picks which of the repeated times is meant.
 */
internal data class QuickTime(val clock: String, val day: Long, val notBefore: Long = 0L) {
    /** The floor to resolve with, only while the editor still shows this clock and date. */
    fun floorFor(clock: String, day: Long) =
        if (clock == this.clock && day == this.day) notBefore else 0L
}

/**
 * [minutes] from [now], rounded up to the next whole minute so it never rings early. The date is
 * kept explicitly, so a reminder made at 23:50 rings tomorrow and not after a full day.
 */
internal fun quickTime(minutes: Int, now: Long, zone: ZoneId = ZoneId.systemDefault()): QuickTime {
    require(minutes > 0)
    val target = now + minutes * 60_000L
    val exact = Instant.ofEpochMilli(target).atZone(zone)
    val whole = exact.withSecond(0).withNano(0)
    val at = if (whole.toInstant() == exact.toInstant()) whole else whole.plusMinutes(1)
    return QuickTime(
        String.format(java.util.Locale.ROOT, "%02d:%02d", at.hour, at.minute),
        at.toLocalDate().toEpochDay(),
        target,
    )
}

internal fun quickLabel(minutes: Int) = if (minutes % 60 == 0) "+${minutes / 60} h" else "+$minutes min"

/** Fills in a one-time alarm N minutes from now. Saving stays with Save. */
@Composable
internal fun QuickReminders(pick: (Int) -> Unit) {
    Panel {
        EditorSection(tr("Quick reminder", "Recordatorio rápido"))
        Hint(
            tr(
                "Rings once, counting from now. Add a label, then save.",
                "Suena una vez, contando desde ahora. Ponle un nombre y guarda.",
            ),
        )
        EqualCells(8.dp, wrapWords = false, Modifier.fillMaxWidth()) {
            for (minutes in QUICK_MINUTES)
                Surface(
                    onClick = { pick(minutes) },
                    shape = RoundedCornerShape(16.dp),
                    color = colors.secondaryContainer,
                    contentColor = colors.onSecondaryContainer,
                ) {
                    Box(
                        Modifier.heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            quickLabel(minutes),
                            style = type.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
        }
    }
}
