package app.bridgealarm

import java.time.*

data class LocalMinuteWindow(val from: Int, val until: Int) {
    init {
        require(from in 0..1439 && until in 0..1439 && (from - until + 1440) % 1440 >= 60)
    }
    companion object {
        // Equal endpoints mean all day only for legacy bubbles.
        fun contains(from: Int, until: Int, minute: Int) =
            if (from < until) minute in from until until else minute >= from || minute < until
    }
    fun inWindow(minute: Int) = contains(from, until, minute)
    fun suppresses(at: Long, zone: ZoneId) =
        Instant.ofEpochMilli(at).atZone(zone).let { inWindow(it.hour * 60 + it.minute) }

    fun nextOpening(at: Long, zone: ZoneId): Long {
        if (!suppresses(at, zone)) return at
        val local = Instant.ofEpochMilli(at).atZone(zone)
        val change = zone.rules.nextTransition(local.toInstant())?.instant
        for (offset in 0L..2L) {
            val end = local.toLocalDate().plusDays(offset).atTime(until / 60, until % 60)
            val first = end.atZone(zone)
            val transition = zone.rules.getTransition(end)
            val candidates = listOfNotNull(first.toInstant(), first.withLaterOffsetAtOverlap().toInstant(),
                transition?.instant, change?.takeIf { it.atZone(zone).toLocalDate() == end.toLocalDate() }).map { it.toEpochMilli() }
            candidates.filter { it > at && !suppresses(it, zone) }.minOrNull()?.let { return it }
        }
        error("No local opening")
    }
}

/** Count is a bound on scheduled ticks, including skipped and quiet ticks. */
data class RepeatRule(
    val anchor: Long,
    val days: Int = 127,
    val intervalHours: Int = 0,
    val endDay: Long = 0,
    val count: Int = 0,
    val leadSeconds: Int = 0,
) {
    init {
        require(days in 0..127 && intervalHours >= 0 && count >= 0)
    }
    fun next(after: Long, zone: ZoneId = ZoneId.systemDefault(), quiet: LocalMinuteWindow? = null,
             skip: Long = 0, wallTime: LocalTime? = null): Long? {
        val lead = leadSeconds * 1000L
        val origin = Instant.ofEpochMilli(anchor).atZone(zone)
        val day = origin.toLocalDate()
        var floor = (if (skip != 0L) maxOf(after, skip) else after) + lead + 1
        // At most 24 distinct wall hours per offset. Bound independently of elapsed time.
        repeat(50) {
            val index: Long
            val target: Long
            if (intervalHours > 0) {
                val step = intervalHours * 3600000L
                index = (floor - anchor + step - 1).coerceAtLeast(0) / step
                target = anchor + index * step
            } else if (days == 0) {
                return (anchor - lead).takeIf { anchor >= floor && it > skip }
            } else {
                val time = wallTime ?: origin.toLocalTime()
                val date = maxOf(day, Instant.ofEpochMilli(floor).atZone(zone).toLocalDate())
                val candidate = (0L..7L).asSequence().map { date.plusDays(it) }
                    .filter { it.dayOfWeek.bit() and days != 0 }
                    .map { it.atTime(time).atZone(zone).toInstant().toEpochMilli() }
                    .firstOrNull { it >= floor } ?: return null
                target = candidate
                val delta = target.localDay(zone) - day.toEpochDay()
                index = delta / 7 * Integer.bitCount(days) +
                    (0L until delta % 7).count { day.plusDays(it).dayOfWeek.bit() and days != 0 }
            }
            if (count > 0 && index >= count || endDay != 0L && target.localDay(zone) > endDay) return null
            val fire = target - lead
            floor = when {
                skip != 0L && fire <= skip -> target + 1
                intervalHours > 0 && quiet != null && quiet.suppresses(fire, zone) ->
                    quiet.nextOpening(fire, zone) + lead
                else -> return fire
            }
        }
        return null
    }
}

val Alarm.isHourly get() = hours > 0
val Alarm.repeats get() = !stopped && (daily || isHourly)
val Alarm.localOverride get() = !manual && (repeats || stopped || pickedMinute >= 0)
fun Alarm.hasFutureRepeat(now: Long) = repeats && active && fire > now
fun Alarm.canStopSeriesEarly(now: Long) = repeats && active && !editsLocked(now)
fun Alarm.canSkipSingleRing(now: Long) = hasFutureRepeat(now) && snoozes == 0 && !editsLocked(now)
fun Alarm.nextRing(after: Long, quiet: LocalMinuteWindow? = null, zone: ZoneId = ZoneId.systemDefault()): Long? {
    if (!repeats) return null
    if (anchor == 0L && !isHourly && clock.isNotBlank()) return nextLocal(after, zone)
    val floor = if (pausedUntil > 0) maxOf(after, LocalDate.ofEpochDay(pausedUntil)
        .atStartOfDay(zone).toInstant().toEpochMilli() - advanceMillis - 1) else after
    val wall = clock.takeIf { !isHourly && it.isNotBlank() }?.let(LocalTime::parse)
    return RepeatRule(anchor.takeIf { it != 0L } ?: start, days.takeIf { it > 0 } ?: 127,
        hours, if (followSpan) spanEnd else endDay, ticks, leadSeconds)
        .next(floor, zone, quiet.takeUnless { bypassQuiet }, skipFire, wall)
}

fun Alarm.project(
    after: Long,
    quiet: LocalMinuteWindow? = null,
    zone: ZoneId = ZoneId.systemDefault(),
): Alarm {
    nextRing(after, quiet, zone)?.let { return rearmedAt(it) }
    if (quiet != null && isHourly && !bypassQuiet) {
        nextRing(after, null, zone)?.let { return rearmedAt(it).copy(state = State.QUEUED) }
    }
    return copy(state = State.DONE, armed = 0)
}

internal fun Alarm.reanchoredForZone(previousZone: ZoneId, newZone: ZoneId, now: Long): Alarm {
    val moved = anchoredIn(previousZone, newZone)
    // A snoozed or recovering ring keeps its time. Only an ordinary next ring is worked out again.
    return if (active && snoozes == 0 && !recovering(now)) moved.project(now, null, newZone) else moved
}

/** Waiting to ring again after a restart cut its ring short (see [recoveredRing]). */
private fun Alarm.recovering(now: Long) =
    snoozes == 0 && active && fire > start - advanceMillis && fire <= now + RING_RECOVERY_MS

/** The repeat's anchor and skip, kept on the same local dates and clock in [newZone]. */
private fun Alarm.anchoredIn(previousZone: ZoneId, newZone: ZoneId): Alarm {
    if (previousZone == newZone || anchor == 0L) return this
    val localDate = LocalDate.ofEpochDay(scheduledDay.takeIf { it > 0L } ?: anchor.localDay(previousZone))
    val shifted = localDate.atTime(LocalTime.parse(clock)).atZone(newZone).toInstant().toEpochMilli()
    val shiftedSkip = if (skipFire != 0L) {
        val skipDate = (skipFire + advanceMillis).localDay(previousZone)
        LocalDate.ofEpochDay(skipDate).atTime(LocalTime.parse(clock)).atZone(newZone)
            .toInstant().toEpochMilli() - advanceMillis
    } else 0L
    return copy(anchor = shifted, skipFire = shiftedSkip)
}

internal data class RefreshUpdate(val row: Alarm, val save: Boolean)

internal fun Alarm.reconciledForRefresh(
    reset: Boolean,
    zoneMoved: Boolean,
    firstRun: Boolean,
    previousZone: ZoneId,
    currentZone: ZoneId,
    now: Long,
): RefreshUpdate? {
    val clockRepeat = manual && !isHourly && !soundTest && clock.isNotEmpty()
    // A ringing alarm is never disturbed, but its repeat still moves to the new zone for its next ring.
    val ringing = if (zoneMoved && clockRepeat && state == State.RINGING) anchoredIn(previousZone, currentZone) else this
    return when {
        reset && state == State.RINGING -> RefreshUpdate(ringing.recoveredRing(now), save = false)
        ringing !== this -> RefreshUpdate(ringing, save = false)
        zoneMoved && clockRepeat && (active || state == State.PAUSED) ->
            if (anchor != 0L) {
                val next = reanchoredForZone(previousZone, currentZone, now)
                val changed = next.fire != fire || next.anchor != anchor ||
                    next.skipFire != skipFire || next.state == State.DONE ||
                    (next.state == State.QUEUED) != (state == State.QUEUED)
                when {
                    changed -> RefreshUpdate(
                        if ((reset || firstRun) && next.state == State.ARMED) next.copy(state = State.DETECTED) else next,
                        save = true,
                    )
                    state == State.ARMED -> RefreshUpdate(copy(state = State.DETECTED), save = false)
                    else -> null
                }
            } else if (snoozes == 0 && active && !recovering(now)) RefreshUpdate(refreshedLocally(now), save = true)
            else if (state == State.ARMED) RefreshUpdate(copy(state = State.DETECTED), save = false)
            else null
        state == State.ARMED -> RefreshUpdate(copy(state = State.DETECTED), save = false)
        else -> null
    }
}

fun List<Alarm>.hourlyRoom(id: String) =
    count { it.id != id && it.isHourly && (it.active || it.state == State.RINGING) } < 10

data class RepeatOptions(
    val hours: Int = 0,
    val ticks: Int = 0,
    val endDay: Long = 0,
    val bypass: Boolean = false,
    val span: Boolean = false,
    val daily: Boolean = false,
) : java.io.Serializable {
    val valid get() = hours >= 0 && ticks >= 0 && endDay >= 0 && !(ticks > 0 && endDay > 0)
    fun allowsLock(minutes: Int) = hours == 0 || minutes < hours * 60L

    fun apply(
        row: Alarm,
        origin: Long,
        now: Long,
        quiet: LocalMinuteWindow?,
        previous: Alarm? = row,
    ): Alarm {
        if (!daily && hours == 0 && !span) return row
        val scheduleChanged = previous == null ||
            previous.anchor != origin || previous.hours != hours || previous.ticks != ticks ||
            previous.endDay != endDay || previous.followSpan != span || !previous.daily ||
            previous.leadSeconds != row.leadSeconds
        val updated = row.copy(anchor = origin, hours = hours, ticks = ticks, endDay = endDay,
            daily = true, days = 127, bypassQuiet = bypass, followSpan = span,
            skipFire = if (scheduleChanged) 0L else previous.skipFire, stopped = false)
        return if (row.state == State.PAUSED || row.snoozes > 0) updated else updated.project(now, quiet)
    }
}

fun Alarm.repeatOptions() = RepeatOptions(hours, ticks, endDay, bypassQuiet, followSpan,
    repeats && !isHourly && days == 127)

fun Alarm.suppressed(window: LocalMinuteWindow?) = isHourly && !bypassQuiet &&
    snoozes == 0 && state != State.RINGING && fire <= start - advanceMillis &&
    window?.suppresses(fire, ZoneId.systemDefault()) == true
