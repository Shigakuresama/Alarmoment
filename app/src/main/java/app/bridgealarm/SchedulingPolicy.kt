package app.bridgealarm

import java.time.ZoneId

internal const val MISSED_AFTER_MS = 10 * 60 * 1000L
internal const val MAX_PHONE_ALARMS = 128

internal data class PhoneQueue(val selected: List<Alarm>, val waiting: List<Alarm>)

/** Only tied instants prefer personal alarms. Storage order and sync order are immaterial. */
internal fun selectPhoneAlarms(rows: List<Alarm>, now: Long): PhoneQueue {
    val eligible =
        rows
            .filter { it.active && it.fire >= now - MISSED_AFTER_MS }
            .sortedWith(compareBy<Alarm> { it.fire }.thenBy { it.shared }.thenBy { it.id })
    return PhoneQueue(eligible.take(MAX_PHONE_ALARMS), eligible.drop(MAX_PHONE_ALARMS))
}

/** A finished alarm is a draft only when the user opens that specific occurrence from Recent. */
internal val Alarm.reusable: Boolean
    get() =
        manual && !soundTest && clock.isNotBlank() && (state == State.DONE || state == State.MISSED)

internal fun Alarm.editableFor(reuseFire: Long?): Boolean =
    if (reuseFire != null) reusable && fire == reuseFire
    else manual && !soundTest && (active || state == State.PAUSED)

internal data class ManualTiming(val at: Long, val skippedDay: Long, val snoozes: Int) {
    fun applyTo(row: Alarm, paused: Boolean) =
        row.copy(
            start = if (snoozes > 0) row.start else at + row.advanceMillis,
            fire = at,
            skippedDay = skippedDay,
            snoozes = snoozes,
            state = if (paused) State.PAUSED else State.DETECTED,
            armed = 0,
        )
}

/** The editor and the serialized writer make the same decision, including after midnight. */
internal fun manualTiming(
    previous: Alarm?,
    clock: String,
    days: Int,
    now: Long,
    zone: ZoneId = ZoneId.systemDefault(),
    scheduledDay: Long = if (days == 0) previous?.scheduledDay ?: 0L else 0L,
    leadSeconds: Int = previous?.leadSeconds ?: 0,
): ManualTiming {
    require(leadSeconds in 0..MAX_ADVANCE_SECONDS)
    val same =
        previous != null &&
            previous.clock == clock &&
            previous.days == days &&
            previous.scheduledDay == scheduledDay &&
            previous.daily == (days > 0)
    if (previous != null && same) {
        if (
            previous.snoozes > 0 &&
                previous.active &&
                previous.fire > now &&
                previous.leadSeconds == leadSeconds
        )
            return ManualTiming(previous.fire, previous.skippedDay, previous.snoozes)
        val next = previous.copy(leadSeconds = leadSeconds).nextLocal(now, zone)
        return ManualTiming(next, previous.skippedDay, 0)
    }
    val advance = leadSeconds * 1_000L
    val target = datedOrNext(days, clock, scheduledDay, now + advance, zone)
    return ManualTiming(target - advance, 0, 0)
}
