package app.bridgealarm

// A lead is a preference. The appointment is the last legitimate point to alert.
// Keep the requested lead on the row so that a later edit restores it automatically.
object CalendarTiming {
    fun alertAt(start: Long, lead: Int, now: Long, old: Alarm? = null): Long {
        val requested = start - lead * 60_000L
        if (old != null && old.start == start) {
            if (old.state == State.DONE || old.state == State.RINGING) return old.fire
            // A notification from Calendar can race the exact alarm broadcast. Never
            // cancel the pending delivery just because its original minute arrived.
            if (
                old.lead == lead &&
                    old.fire == requested &&
                    (old.state == State.ARMED || old.state == State.DETECTED && old.armed > 0L) &&
                    now - requested in 0L..600_000L
            )
                return old.fire
            // A fallback that has already reached the start time must not move backwards.
            if (now >= start && old.lead == lead && old.fire == start) return start
        }
        return if (requested <= now && start > now) start else requested
    }
}

val Alarm.atStartInsteadOfLead: Boolean
    get() = !manual && lead > 0 && fire == start && snoozes == 0

fun Alarm.startSuffix(): String =
    if (atStartInsteadOfLead && state == State.ARMED) tr("  ·  At start", "  ·  Al empezar") else ""

// Both the headline and list use the same ordered snapshot. The headline is a summary,
// so it must never consume the first (sometimes only) row in the list.
fun List<Alarm>.comingUp(): List<Alarm> = filter {
    it.active
}
    .sortedWith(compareBy(Alarm::fire, Alarm::id))

fun remainingText(at: Long, now: Long): String {
    val mins = ((at - now + 59_999L) / 60_000L).coerceAtLeast(0)
    val hours = mins / 60
    val days = hours / 24
    return when {
        mins == 0L -> tr("Due now", "Ahora")
        mins < 60 -> tr("In $mins min", "En $mins min")
        hours < 24 -> {
            val rest = if (mins % 60 == 0L) "" else " ${mins % 60} min"
            tr("In $hours h$rest", "En $hours h$rest")
        }
        else -> {
            val rest = if (hours % 24 == 0L) "" else " ${hours % 24} h"
            tr("In $days d$rest", "En $days d$rest")
        }
    }
}
