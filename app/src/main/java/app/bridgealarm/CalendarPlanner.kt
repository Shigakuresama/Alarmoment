package app.bridgealarm

import java.time.ZoneId

data class CalendarChange(val previous: Alarm?, val next: Alarm)

data class EventSelection(val source: String, val key: EventKey)

// Reconcile all successful reads together. A source that failed is never presumed empty.
// The matching rules deliberately ignore titles and times. A second calendar containing
// an independently live copy is not evidence that the original item was moved.
object CalendarPlanner {
    private data class Candidate(
        val read: ReadCalendar,
        val item: Occurrence,
        val old: Alarm?,
    )

    fun changes(
        reads: List<ReadCalendar>,
        saved: List<Alarm>,
        now: Long,
        enable: EventSelection? = null,
        model: TitleGenerator? = null,
    ): List<CalendarChange> {
        val zone = ZoneId.systemDefault()
        val bySource = saved.groupBy { it.source }
        val candidates = reads.flatMap { read ->
            val before = bySource[read.source.id].orEmpty()
            val index = before.associateBy { it.eventKey() }
            val temporary =
                before
                    .filter { it.rowId != 0L && it.event == digest("local:" + it.rowId) }
                    .associateBy { it.rowId to it.slot }
            read.scan.events.mapNotNull { raw ->
                val item = raw.forCalendarTime(read.source.allDayMinutes, zone)
                val old = index[item.eventKey()] ?: temporary[item.rowId to item.slot]
                // A new all-day event may already have passed at the chosen local time.
                if (item.allDay && old == null && item.start <= now) return@mapNotNull null
                Candidate(read, item, old)
            }
        }
        val gone = candidates.filter {
            (it.item.missing || it.item.cancelled) &&
                it.old != null &&
                it.old.state !in listOf(State.DONE, State.RINGING, State.MISSED)
        }
        val moved = mutableMapOf<EventSelection, Alarm>()
        val retired = hashSetOf<String>()
        if (gone.isNotEmpty()) {
            val arrivals = candidates.filter {
                !it.item.excluded && !it.item.missing && it.old == null
            }
            val matches =
                arrivals
                    .mapNotNull { incoming ->
                        val item = incoming.item
                        val found = gone.singleOrNull {
                            val a = it.old!!
                            a.slot == item.slot &&
                                (a.event == item.event ||
                                    (a.transfer.isNotEmpty() && a.transfer == item.transfer) ||
                                    (a.rowId != 0L &&
                                        a.rowId == item.rowId &&
                                        a.event == digest("local:" + a.rowId))) &&
                                it.read.calendar.account == incoming.read.calendar.account
                        }
                        if (found != null) incoming to found.old!! else null
                    }
                    .groupBy { it.second.id }
            for (group in matches.values) {
                val (incoming, old) = group.singleOrNull() ?: continue
                moved[EventSelection(incoming.read.source.id, incoming.item.eventKey())] = old
                retired += old.id
            }
        }

        // A provider rebuild can remove every master at once. Preserve several independent
        // alarms until another full pass, but act immediately on explicit cancellations/moves.
        val bulkDisappearance =
            candidates
                .filter { it.item.missing && it.old?.active == true && it.old.id !in retired }
                .groupBy { it.read.source.id }
                .filterValues { group -> group.map { it.item.event }.distinct().size >= 2 }
                .keys
        val changes = mutableListOf<CalendarChange>()
        val allocated = saved.mapTo(hashSetOf()) { it.id }
        for (candidate in candidates) {
            val (read, item, existing) = candidate
            if (existing != null && existing.id in retired) continue
            val previous = moved[EventSelection(read.source.id, item.eventKey())] ?: existing
            val rule = read.source
            val selecting =
                enable != null &&
                    enable.source == rule.id &&
                    enable.key == item.eventKey() &&
                    !item.excluded &&
                    !item.missing &&
                    item.start > now &&
                    existing?.state != State.RINGING
            // Browsing a pick-only calendar does not create a persisted skipped
            // alarm for every private appointment on that account.
            if (rule.mode == Mode.SELECT && previous == null && !selecting) continue
            val phrase = read.phraseFor(item, previous, selecting, model)
            val seed =
                when {
                    selecting -> {
                        val fresh =
                            Rules.merge(
                                rule.copy(mode = Mode.TIMED),
                                item,
                                null,
                                now,
                                phrase,
                            )!!
                        fresh.copy(id = previous?.id ?: fresh.id, custom = true)
                    }
                    previous != null && previous.source != rule.id -> {
                        // A move uses destination defaults. Keep a deliberate exclusion, even
                        // across calendars. A title change alone never changes the alarm's ID.
                        val skip = previous.custom && previous.state == State.SKIP
                        previous.copy(
                            source = rule.id,
                            custom = skip,
                            state = if (skip) State.SKIP else State.CANCELLED,
                            armed = 0,
                            snoozes = 0,
                        )
                    }
                    else -> previous
                }
            val holdOff =
                item.missing &&
                    rule.id in bulkDisappearance &&
                    previous != null &&
                    previous.missingSince > 0 &&
                    now - previous.missingSince in 0L until 900000L
            if (holdOff) continue
            var next = Rules.merge(rule, item, seed, now, phrase) ?: continue
            if (previous == null && !allocated.add(next.id)) {
                // A previously moved identity may now be owned by another live event.
                next = next.copy(id = java.util.UUID.randomUUID().toString())
            }
            if (next != previous) changes.add(CalendarChange(previous, next))
        }
        return changes
    }
}
