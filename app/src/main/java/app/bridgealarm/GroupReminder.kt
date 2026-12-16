package app.bridgealarm

internal fun Alarm.hasPersonalGroupTime(event: SharedTime): Boolean =
    shared && !friend && custom && leadSeconds != event.lead * 60

/** Match only the signed-in member and the one occurrence shown in the editor. */
internal fun SharedView.groupOccurrence(row: Alarm, now: Long): SharedTime? {
    if (restricted || restored || uid != row.series || !row.source.startsWith("group:")) return null
    if (!row.active || row.snoozes != 0 || row.fire <= now || row.start <= now) return null
    val group = group(row.source.removePrefix("group:")) ?: return null
    if (!group.joined || me !in group.activePhones) return null
    return group.events.singleOrNull {
        it.id == row.event && it.revision == row.slot && it.at == row.start
    }
}

/**
 * A null override follows the group again. No organizer permissions or remote edit are involved.
 */
internal fun Alarm.withGroupReminder(
    expected: Alarm,
    view: SharedView,
    seconds: Int?,
    now: Long,
): Alarm? {
    val event = view.groupOccurrence(this, now) ?: return null
    if (
        id != expected.id ||
            source != expected.source ||
            event.id != expected.event ||
            slot != expected.slot ||
            series != expected.series ||
            start != expected.start ||
            fire != expected.fire ||
            leadSeconds != expected.leadSeconds ||
            custom != expected.custom
    )
        return null
    val groupLead = event.lead * 60
    val early = seconds ?: groupLead
    if (early !in 0..MAX_ADVANCE_SECONDS) return null
    val personal = early != groupLead
    if (personal && start - early * 1000L <= now) return null
    return copy(
        custom = personal,
        leadSeconds = early,
        fire = CalendarTiming.alertAt(start, early, now),
        detected = now,
        armed = 0,
        state = State.DETECTED,
    )
}
