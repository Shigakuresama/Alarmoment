package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class ShortNoticeTest {
    private val now = 100_000_000L
    private val min = 60_000L
    private val cal = CalendarChoice("a", 1, "Appointments", "lab", true, false)
    private val rule = Source(cal.id, Mode.TIMED, 30 * 60, Task.PHRASE)
    private val item = Occurrence("event", 0, "Team standup", now + 19 * min)

    private fun merge(
        event: Occurrence = item,
        old: Alarm? = null,
        time: Long = now,
        ruleToUse: Source = rule,
    ) = Rules.merge(ruleToUse, event, old, time, "Ready")

    private val fallback = merge()!!.copy(state = State.ARMED, armed = now + 2)

    @Test
    fun earlyReminderCaptionOnlyAppliesWhenScheduledAtTheEventStart() {
        assertTrue(fallback.startSuffix().isNotBlank())
        for (state in State.entries.filter { it != State.ARMED }) assertEquals(
            "",
            fallback.copy(state = state).startSuffix(),
        )
        assertEquals("", fallback.copy(snoozes = 1).startSuffix())
        assertEquals("", fallback.copy(leadSeconds = 0).startSuffix())
        assertEquals("", fallback.copy(fire = item.start - 30 * min).startSuffix())
    }

    @Test
    fun lateLeadAtStartKeepsRequestedLeadAndIsIdempotent() {
        assertTrue(fallback.atStartInsteadOfLead)
        assertEquals(item.start, fallback.fire)
        assertEquals(30 * 60, fallback.leadSeconds)
        assertEquals(fallback, merge(old = fallback, time = now + 10 * min))
        assertEquals(fallback, merge(old = fallback, time = item.start))
        assertEquals(fallback, merge(old = fallback, time = item.start + 1000))
    }

    @Test
    fun betaThreeMissedRowRepairedOnUpgrade() {
        val missed = fallback.copy(fire = item.start - 30 * min, state = State.MISSED, armed = 0)
        val repaired = merge(old = missed)!!
        assertEquals(item.start, repaired.fire)
        assertEquals(missed.id, repaired.id)
        assertEquals(State.DETECTED, repaired.state)
        assertEquals(State.MISSED, merge(old = missed, time = item.start + 1)!!.state)
    }

    @Test
    fun moveInBothDirectionsRestoresLead() {
        val early = merge(item.copy(start = now + 65 * min), fallback)!!
        assertEquals(now + 35 * min, early.fire)
        val late = merge(item, early.copy(state = State.ARMED))!!
        assertEquals(early.id, late.id)
        assertEquals(fallback.fire, late.fire)
        assertEquals(State.DETECTED, late.state)
        assertEquals(State.CANCELLED, merge(item.copy(excluded = true), late)!!.state)
    }

    @Test
    fun preserveDeliveriesInFlightAndNeverReplayAnswers() {
        val earlier = fallback.copy(fire = now - 11 * min)
        val at = earlier.fire
        assertEquals(earlier, merge(old = earlier, time = at + 900))
        val solved = earlier.copy(state = State.DONE)
        assertEquals(solved.fire, merge(old = solved)!!.fire)
        assertEquals(State.DONE, merge(old = solved)!!.state)
        val snoozing = earlier.copy(fire = now + 3 * min, snoozes = 1)
        assertEquals(snoozing, merge(old = snoozing))
        assertEquals(
            State.SKIP,
            merge(old = earlier.copy(custom = true, state = State.SKIP))!!.state,
        )
    }

    @Test
    fun onlyEligibleUpcomingEventsCanFallBack() {
        assertEquals(State.MISSED, merge(item.copy(start = now))!!.state)
        assertNull(merge(item.copy(excluded = true)))
        assertNull(merge(ruleToUse = rule.copy(mode = Mode.PREFIX)))
        assertEquals(State.SKIP, merge(ruleToUse = rule.copy(mode = Mode.SELECT))!!.state)
        assertEquals(now + min, merge(item.copy(start = now + 31 * min))!!.fire)
        assertEquals(now + 30 * min, merge(item.copy(start = now + 30 * min))!!.fire)
    }

    @Test
    fun pickModeStoresOnlyExplicitlySelectedEvents() {
        val scan =
            ReadCalendar(
                rule.copy(mode = Mode.SELECT),
                cal,
                CalendarScan(listOf(item, item.copy(event = "other"))),
            )
        assertTrue(CalendarPlanner.changes(listOf(scan), emptyList(), now).isEmpty())
        val enabled =
            CalendarPlanner.changes(
                listOf(scan),
                emptyList(),
                now,
                EventSelection(cal.id, item.eventKey()),
            )
        assertEquals(item.event, enabled.single().next.event)
    }

    @Test
    fun selectionKeepsAdvanceForLaterEdits() {
        val only = rule.copy(mode = Mode.SELECT)
        val read = ReadCalendar(only, cal, CalendarScan(listOf(item)))
        val selected =
            CalendarPlanner.changes(
                    listOf(read),
                    emptyList(),
                    now,
                    EventSelection(only.id, item.eventKey()),
                )
                .single()
                .next
        assertTrue(selected.custom)
        assertEquals(item.start, selected.fire)
        assertEquals(30 * 60, selected.leadSeconds)
    }

    @Test
    fun onlyAlarmIsVisibleAndRowsSortByAlertRatherThanEventTime() {
        assertEquals(listOf(fallback), listOf(fallback).comingUp())
        val later = fallback.copy(id = "other", fire = now + 21 * min)
        val last = fallback.copy(id = "third", fire = now + 3 * min)
        val rows =
            listOf(
                later,
                fallback,
                last,
                fallback.copy(state = State.MISSED),
                fallback.copy(state = State.PAUSED),
            )
        assertEquals(listOf(last, fallback, later), rows.comingUp())
    }

    @Test
    fun countdownRoundsUpWithoutShowingNegativeTime() {
        assertEquals("In 19 min", remainingText(item.start, now + 29_000L))
        assertEquals("In 1 h 15 min", remainingText(now + 75 * min, now))
        assertEquals("Due now", remainingText(now, now + 1))
    }
}
