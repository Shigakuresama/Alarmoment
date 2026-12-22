package app.bridgealarm

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.DayOfWeek

internal fun Alarm.repeatLabel(): String =
    if (isHourly) tr("Every $hours h", "Cada $hours h")
    else if (pattern() == Pattern.CUSTOM)
        DayOfWeek.entries.filter { days and it.bit() != 0 }.joinToString(" · ") { it.shortName() }
    else pattern().label()

/** Keep the first actions close to the time. Verification details are available on demand. */
@Composable
internal fun NextActions(
    a: MainActivity,
    alarm: Alarm,
    source: String?,
    openSource: (() -> Unit)?,
    edit: () -> Unit,
    practice: () -> Unit,
) {
    var why by rememberSaveable(alarm.id) { mutableStateOf(false) }
    val view by a.engine().data.collectAsStateWithLifecycle()
    val category = view.category(alarm)
    val undo = alarm.manual && alarm.canUndoSkip(a.wallTime)
    val lockNow = LocalLockNow.current
    val locked = alarm.editsLocked(lockNow)
    val canSkip =
        alarm.canSkipSingleRing(lockNow) &&
            alarm.snoozes == 0 &&
            !alarm.pausedOn(a.wallTime) &&
            !locked
    Panel {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Give the name the whole first line before moving the action to its own line.
            val narrow = maxWidth / LocalDensity.current.fontScale < 253.dp
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                maxItemsInEachRow = if (narrow) 1 else 2,
            ) {
                Row(
                    Modifier.weight(1f).align(Alignment.CenterVertically),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (category != null) CategoryBadge(category)
                    else
                        Icon(
                            when {
                                !alarm.manual -> Icons.Outlined.DateRange
                                alarm.repeats -> Icons.Outlined.Repeat
                                else -> Icons.Outlined.Alarm
                            },
                            null,
                            tint = colors.primary,
                        )
                    val schedule =
                        if (alarm.manual) alarm.repeatLabel()
                        else source ?: tr("Calendar", "Calendario")
                    Column(Modifier.weight(1f)) {
                        Text(
                            category?.name ?: schedule,
                            fontWeight = FontWeight.SemiBold,
                            style = type.titleMedium,
                        )
                        if (category != null && category.name != schedule) Hint(schedule)
                    }
                }
                if (alarm.manual && locked)
                    Box(Modifier.align(Alignment.CenterVertically)) { LockMark(a, alarm) }
                else if (alarm.manual)
                    TextButton(edit, Modifier.align(Alignment.CenterVertically)) {
                        if (category == null) {
                            Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(7.dp))
                        }
                        Text(tr("Edit", "Editar"))
                    }
                else if (openSource != null)
                    TextButton(openSource, Modifier.align(Alignment.CenterVertically)) {
                        Text(tr("Events", "Citas"))
                        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp))
                    }
            }
        }
        CompletionNote(a, alarm)
        EditGraceNote(a, alarm)
        PausedNote(a, alarm)
        AnimatedVisibility(undo) {
            Text(
                tr("Next occurrence skipped", "Omitida la próxima repetición"),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = type.bodyMedium,
                color = colors.primary,
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stacked = maxWidth < 260.dp || LocalDensity.current.fontScale > 1.25f
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                maxItemsInEachRow = if (stacked) 1 else 2,
            ) {
                val action = Modifier.weight(1f).heightIn(min = 48.dp)
                val space = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                FilledTonalButton(practice, action, contentPadding = space) {
                    Icon(Icons.Outlined.PlayArrow, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(tr("Practice", "Practicar"))
                }
                if (!alarm.manual) {
                    OutlinedButton({ why = !why }, action, contentPadding = space) {
                        Text(
                            if (why) tr("Hide details", "Ocultar detalles")
                            else tr("Why this time?", "¿Por qué a esta hora?"),
                        )
                    }
                } else if (canSkip)
                    OutlinedButton(
                        { a.engine().skipNext(alarm.id) },
                        action,
                        contentPadding = space,
                    ) {
                        Icon(
                            if (undo) Icons.Outlined.Restore else Icons.Outlined.SkipNext,
                            null,
                            Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            if (undo) tr("Undo skip", "Deshacer")
                            else if (alarm.isHourly) alarm.skipLabel(a)
                            else tr("Skip next", "Omitir una"),
                        )
                    }
            }
        }
        AnimatedVisibility(why) { TimeReason(a, alarm) }
    }
}

internal class AlarmScheduleSummary(alarm: Alarm, a: MainActivity) {
    val text = alarm.repeatLabel() + " · " + a.stamp(alarm.fire) +
        (a.engine().options.hourlyWindow()?.takeIf { alarm.isHourly && !alarm.bypassQuiet }?.let {
            tr(" · Quiet ", " · Silencio ") + minuteLabel(it.from) + "–" + minuteLabel(it.until)
        } ?: "")
}

internal fun Alarm.skipLabel(a: MainActivity): String {
    if (!isHourly) return tr("Skip next alarm", "Omitir la próxima alarma")
    val ring = a.time(fire)
    val next = nextRing(fire, a.engine().options.hourlyWindow())?.let { a.time(it) }
        ?: tr("None", "Ninguna")
    return tr("Skip $ring ring · Next: $next", "Omitir $ring · Siguiente: $next")
}
