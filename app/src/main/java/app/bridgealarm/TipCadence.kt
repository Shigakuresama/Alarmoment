package app.bridgealarm

import java.util.concurrent.TimeUnit

private val visitGap = TimeUnit.HOURS.toMillis(3)
private val tipGap = TimeUnit.DAYS.toMillis(7)
private val nearAlarm = TimeUnit.MINUTES.toMillis(20)

/**
 * Count spaced visits. Rotation, quick restarts and returning from permission prompts don't count.
 */
internal data class TipCadence(
    val visits: Int = 0,
    val lastVisit: Long = 0,
    val lastShown: Long = 0,
    val next: Int = 0,
) {
    fun visit(now: Long): TipCadence {
        if (now <= 0) return this
        if (now < lastVisit || now < lastShown)
            return copy(lastVisit = now, lastShown = minOf(now, lastShown))
        if (lastVisit != 0L && now - lastVisit < visitGap) return this
        if (visits < 3 || (lastShown != 0L && now - lastShown < tipGap))
            return copy(visits = (visits + 1).coerceIn(1, 3), lastVisit = now)
        return TipCadence(0, now, now, (next + 1) % OpeningTip.entries.size)
    }

    fun offered(after: TipCadence): OpeningTip? =
        if (after.lastShown > lastShown) OpeningTip.entries.getOrNull(next) else null
}

internal fun ViewData.freeForTip(now: Long): Boolean {
    if (!ready || error.isNotBlank()) return false
    var upcoming = false
    for (row in alarms) {
        if (row.state == State.RINGING || row.soundTest) return false
        if (!row.active) continue
        if (row.state != State.ARMED || row.fire <= now + nearAlarm || row.snoozes > 0) return false
        upcoming = true
    }
    return upcoming
}

internal enum class OpeningTip(val page: Destination) {
    PRACTICE(Destination.CHALLENGES),
    GRADUAL(Destination.SOUNDS),
    BUBBLE(Destination.BUBBLES),
    ASSISTANT(Destination.ASSISTANT),
    BACKGROUND(Destination.FACE),
}
