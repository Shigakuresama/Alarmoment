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
        val raw: Occurrence,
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
            read.scan.events.map { raw ->
                val old = index[raw.eventKey()] ?: temporary[raw.rowId to raw.slot]
                val minute = old?.pickedMinute?.takeIf { it >= 0 } ?: read.source.allDayMinutes
                val item = raw.forCalendarTime(minute, zone)
                Candidate(read, raw, item, old)
            }
        }
        // A native series replaces the former standalone master. Retire the rolling
        // row even when a provider returns only the new instances and no old master.
        val superseded = candidates.filter { it.item.slot != 0L && it.item.series.isNotEmpty() &&
            !it.item.excluded && !it.item.missing }.map { it.read.source.id to it.item.event }.toSet()
        val gone = candidates.filter {
            (it.item.missing || it.item.cancelled) &&
                it.old != null &&
                it.old.state !in listOf(State.DONE, State.RINGING, State.MISSED)
        }
        val moved = mutableMapOf<EventSelection, Alarm>()
        val retired = hashSetOf<String>()
        if (gone.isNotEmpty()) {
            val arrivals = candidates.filter {
                !it.raw.excluded && !it.item.missing && it.old == null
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
        for (old in saved) {
            if (old.slot == 0L && old.active && old.repeats && (old.source to old.event) in superseded) {
                changes.add(CalendarChange(old, old.copy(state = State.CANCELLED, armed = 0)))
                retired += old.id
            }
        }
        val allocated = saved.mapTo(hashSetOf()) { it.id }
        for (candidate in candidates) {
            val (read, raw, initialItem, existing) = candidate
            if (existing != null && existing.id in retired) continue
            val previous = moved[EventSelection(read.source.id, initialItem.eventKey())] ?: existing
            val item =
                if (previous != null && existing == null && previous.pickedMinute >= 0)
                    raw.forCalendarTime(previous.pickedMinute, zone)
                else initialItem
            // A new all-day event may already have passed at the chosen local time.
            if (item.allDay && previous == null && item.start <= now) continue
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
                        // A move uses destination defaults. Keep a deliberate exclusion or picked
                        // all-day alarm, even across calendars. A title change alone never changes the alarm's ID.
                        val skip = previous.custom && previous.state == State.SKIP
                        val keepPick = previous.pickedMinute >= 0
                        previous.copy(
                            source = rule.id,
                            custom = skip || keepPick,
                            pickedMinute = if (keepPick) previous.pickedMinute else -1,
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
