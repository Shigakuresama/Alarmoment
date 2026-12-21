package app.bridgealarm

import org.json.JSONArray

private val occurrenceDate = Regex("""\d{4}-\d\d-\d\d""")

// The server identifies a recurring manual alarm by rule/date. Its later
// occurrences stay armed offline even when Home shows only the next date.
internal fun List<Alarm>.nextPerSeries(): List<Alarm> {
    val shown = mutableSetOf<Pair<String, String>>()
    return filter { row ->
        !row.shared ||
            row.friend ||
            row.snoozes > 0 ||
            !occurrenceDate.matches(row.event.substringAfterLast('/')) ||
            shown.add(row.source to row.event.substringBeforeLast('/'))
    }
}

data class PhoneSlot(val group: String, val event: SharedTime, val rowId: String)

data class SharedPlan(
    val write: List<Alarm>,
    val withdraw: List<Alarm>,
    val slots: List<PhoneSlot>,
) {
    fun receipts(rows: List<Alarm>, now: Long, exact: Boolean = true): JSONArray {
        val index = rows.associateBy { it.id }
        val items = JSONArray()
        for ((group, e, id) in slots) {
            val row = index[id] ?: continue
            val state =
                when {
                    row.state == State.RINGING -> "ringing"
                    row.state == State.DONE -> "stopped"
                    row.state == State.MISSED -> "missed"
                    row.active && !exact -> "permission"
                    row.state == State.QUEUED -> "queued"
                    row.state == State.ARMED && row.snoozes > 0 -> "snoozed"
                    row.start != e.at -> "unavailable"
                    row.state == State.ARMED &&
                        row.fire > now &&
                        (row.hasPersonalGroupTime(e) ||
                            (row.fire != e.at && row.fire != e.requested)) -> "personal"
                    row.state == State.ARMED && row.fire > now -> "armed"
                    else -> "unavailable"
                }
            items.put(
                payload(
                    "group" to group,
                    "event" to e.id,
                    "revision" to e.revision,
                    "at" to row.fire,
                    "state" to state,
                ),
            )
        }
        return items
    }

    companion object {
        fun forPhone(
            view: SharedView?,
            saved: List<Alarm>,
            now: Long,
            task: Task,
            phrase: String,
        ): SharedPlan {
            val old = saved.filter { it.shared }.associateBy { it.id }
            val local =
                saved
                    .filter {
                        !it.manual && it.pickedMinute < 0 &&
                            !it.shared &&
                            (it.active || it.state == State.RINGING || it.state == State.DONE)
                    }
                    .groupBy { it.source }
            val wanted = mutableSetOf<String>()
            val changes = mutableListOf<Alarm>()
            val slots = mutableListOf<PhoneSlot>()

            fun project(
                g: AlarmGroup,
                e: SharedTime,
                check: Boolean = false,
                strictCheck: Boolean = false,
            ) {
                val me = checkNotNull(view)
                val id = digest("shared\u0000${me.uid}\u0000${g.id}\u0000${e.id}")
                val row = old[id]
                // Recovery is per person and occurrence, never a group-wide stop. A stale
                // phone can have lost its last local write or have no row after a device move.
                // A live challenge and all private calendar alarms stay under local control.
                if (
                    !check && row?.state != State.RINGING && g.receipt(me.me, e)?.state == "stopped"
                ) {
                    if (row != null) {
                        wanted.add(id)
                        slots.add(PhoneSlot(g.id, e, id))
                        val done = row.copy(state = State.DONE, slot = e.revision)
                        if (done != row) changes.add(done)
                    }
                    return
                }
                val feed = g.feeds.firstOrNull { it.id == e.feed }
                if (feed != null) {
                    val source = local.keys.firstOrNull { sharedSource(g.id, it) == feed.source }
                    val personal =
                        local[source].orEmpty().firstOrNull {
                            it.start == e.at &&
                                e.id == feed.id + "/" + sharedEvent(g.id, it.eventKey())
                        }
                    if (
                        personal != null &&
                            row?.state != State.RINGING &&
                            row?.state != State.DONE &&
                            (row == null || row.snoozes == 0)
                    ) {
                        // The already-scheduled personal occurrence is the receipt. Never arm
                        // twice.
                        slots.add(PhoneSlot(g.id, e, personal.id))
                        return
                    }
                }
                wanted.add(id)
                if (!check) slots.add(PhoneSlot(g.id, e, id))
                val source = (if (check) "check:" else "group:") + g.id
                val name =
                    if (check) tr("Friend check-in", "Reto con amigo")
                    else g.name + " · " + e.caption()
                val same = row != null && row.start == e.at
                // The row ID includes the member, group and occurrence. Never transfer
                // a phone's preference to another member or the next day in a series.
                val personal = row?.takeIf {
                    !check &&
                        it.custom &&
                        it.series == me.uid &&
                        it.leadSeconds in 0..MAX_ADVANCE_SECONDS
                }
                val advance = personal?.leadSeconds ?: (e.lead * 60)
                val next =
                    when {
                        row != null && row.state == State.RINGING ->
                            row.copy(strictAccountability = if (check) strictCheck else row.strictAccountability)
                        // A time edit is still the same occurrence. Neither a stop nor a snooze is
                        // an invitation to ring again.
                        row != null &&
                            (row.state == State.DONE || (row.snoozes > 0 && row.active)) ->
                            row.copy(title = name, slot = e.revision)
                        row != null &&
                            same &&
                            (row.state == State.MISSED ||
                                (row.active &&
                                    row.leadSeconds == advance &&
                                    (row.state == State.ARMED || row.fire > now))) ->
                            row.copy(title = name, slot = e.revision)
                        else -> {
                            val missed = e.at <= now
                            val fire = CalendarTiming.alertAt(e.at, advance, now)
                            Alarm(
                                id = id,
                                title = name,
                                start = e.at,
                                task = if (check) Task.PHRASE else (personal?.task ?: task).takeIf { it.isChallenge } ?: Task.PHRASE,
                                source = source,
                                event = e.id,
                                slot = e.revision,
                                custom = personal != null,
                                leadSeconds = advance,
                                fire = fire,
                                state = if (missed) State.MISSED else State.DETECTED,
                                phrase =
                                    if (check) tr("I am awake and ready", "Estoy despierto y listo")
                                    else personal?.phrase ?: phrase,
                                detected = now,
                                series = me.uid,
                                strictAccountability = check && strictCheck,
                            )
                        }
                    }
                if (row != next) changes.add(next)
            }

            if (view != null)
                for (g in view.groups.filter { it.joined }) {
                    for (e in g.events) project(g, e)
                    for (c in g.checks) if (c.by == view.me && c.state == "accepted")
                        project(g, SharedTime(c.id, c.revision, c.at), true, c.strict)
                }
            // Remote changes cannot dismiss an alarm already sounding on this phone.
            return SharedPlan(
                changes,
                old.values.filter { it.id !in wanted && it.state != State.RINGING },
                slots,
            )
        }
    }
}
