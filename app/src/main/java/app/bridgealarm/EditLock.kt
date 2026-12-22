package app.bridgealarm

import androidx.compose.runtime.*
import kotlinx.coroutines.delay

/** Lock immediately: from saving until the alarm rings. */
internal const val LOCK_UNTIL_RINGS = -1

/** The editor's choices for "Prevent last-minute edits", in minutes. */
internal val editLockPresets = listOf(0, 15, 30, 60, 120, LOCK_UNTIL_RINGS)

/**
 * A repeating alarm locked "until it rings" opens for this long after each answer, so the person
 * can change or remove it later. Otherwise the very next repeat would lock it again forever.
 */
internal const val EDIT_WINDOW_AFTER_ANSWER_MS = 15 * 60_000L

/** A network time correction can place the answer a moment in the future. */
private const val CLOCK_SKEW_MS = 60_000L

/**
 * When a repeating alarm that locks "until it rings" closes its edit window after an answer, or
 * null outside that window. The end never moves, so a clock set back can't extend it.
 */
internal fun Alarm.editGraceUntil(now: Long): Long? {
    if (!hasFutureRepeat(now) || lockEditsMinutes >= 0 || completedAt <= 0L || fire <= now) return null
    if (now - completedAt !in -CLOCK_SKEW_MS until EDIT_WINDOW_AFTER_ANSWER_MS) return null
    return completedAt + EDIT_WINDOW_AFTER_ANSWER_MS
}

internal fun editLockLabel(minutes: Int) =
    when {
        minutes == 0 -> tr("Off", "Desactivado")
        minutes < 0 -> tr("Lock immediately until it rings", "Bloquear hasta que suene")
        minutes % 60 == 0 -> tr("${minutes / 60} h before", "${minutes / 60} h antes")
        else -> tr("$minutes min before", "$minutes min antes")
    }

/**
 * True while nobody may edit, delete, switch off, pause or skip this alarm. Solving its
 * challenge (or the friend check-in flow) still stops it as usual.
 */
internal fun Alarm.editsLocked(now: Long): Boolean {
    if (state == State.RINGING && strictAccountability) return true
    if (!active || lockEditsMinutes == 0) return false
    if (lockEditsMinutes < 0) return editGraceUntil(now) == null
    return fire - now <= lockEditsMinutes * 60_000L
}

internal fun Alarm.lockNote(now: Long): String =
    when {
        state == State.RINGING ->
            tr(
                "Strict accountability · Solve the challenge to stop it",
                "Responsabilidad estricta · Resuelve el reto para detenerla",
            )
        lockEditsMinutes < 0 ->
            tr(
                "Locked until it rings · No edits, pauses or deletes",
                "Bloqueada hasta que suene · Sin cambios, pausas ni borrado",
            )
        else ->
            tr(
                "Locked · Changes reopen after it rings",
                "Bloqueada · Podrás cambiarla después de que suene",
            )
    }

/** Soonest future instant (> [now]) when this alarm enters its edit lock or exits edit grace. */
internal fun Alarm.nextLockTransitionAt(now: Long): Long? {
    if (!active || lockEditsMinutes == 0) return null
    if (lockEditsMinutes < 0) return editGraceUntil(now)?.let { minOf(it, fire) }
    return (fire - lockEditsMinutes * 60_000L).takeIf { it > now }
}

/** One lock clock per screen, so a long list doesn't run a timer for every row. */
internal val LocalLockNow = compositionLocalOf { System.currentTimeMillis() }

/** Remember a clock that updates immediately on lock/grace transitions, not only once per minute. */
@Composable
internal fun rememberLockNow(baseNow: Long, alarms: List<Alarm>): Long {
    var tickNow by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val current = maxOf(baseNow, tickNow)
    val next = alarms.mapNotNull { it.nextLockTransitionAt(current) }.minOrNull()
    LaunchedEffect(next, baseNow) {
        if (next != null) {
            val wait = (next - System.currentTimeMillis()).coerceAtLeast(0L)
            delay(wait + 50L)
            tickNow = System.currentTimeMillis()
        }
    }
    return current
}
