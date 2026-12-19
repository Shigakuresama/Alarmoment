package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class CalendarEventsTest {
    private val hour = 3_600_000L
    private val now = 1_800_000_000_000L
    private val standup =
        Alarm(
            "standup-1",
            "Team standup",
            now + 10 * hour,
            Task.MATH,
            source = "studio",
            event = "standup",
            slot = now + 10 * hour,
            leadSeconds = 900,
            state = State.ARMED,
        )
    private val standupNext =
        standup.copy(id = "standup-2", start = now + 34 * hour, slot = now + 34 * hour, fire = now + 34 * hour - 900_000)
    private val dentist =
        Alarm(
            "dentist",
            "Dentist",
            now + 5 * hour,
            Task.CODE,
            source = "home",
            event = "dentist",
            leadSeconds = 3600,
            state = State.ARMED,
        )
    private val personal = Alarm("walk", "Walk", now + 2 * hour, Task.MATH, state = State.ARMED)
    private val shared = personal.copy(id = "group", source = "group:team")
    private val past = dentist.copy(id = "old", event = "old", state = State.DONE)

    @Test
    fun eventsAreOrderedByStartAndOnlyCalendarAlarmsAreGrouped() {
        val groups =
            eventGroups(
                listOf(standup, standupNext, dentist, personal, shared, past),
                setOf("studio", "home"),
            )
        assertEquals(listOf("Dentist", "Team standup"), groups.linked.map { it.title })
        assertEquals(listOf(listOf(dentist), listOf(standup)), groups.linked.map { it.rows })
        assertTrue(groups.unlinked.isEmpty())
    }

    @Test
    fun aRepeatingEventAppearsOnceAtItsNextOccurrence() {
        val series = eventGroups(listOf(standupNext, standup), setOf("studio")).linked.single()
        assertEquals(standup.start, series.start)
        assertEquals(listOf(standup), series.rows)
        assertEquals(1, series.later)
        // After the first one rings, the next occurrence takes its place.
        val later =
            eventGroups(listOf(standup.copy(state = State.DONE), standupNext), setOf("studio"))
        assertEquals(standupNext.start, later.linked.single().start)
        assertEquals(0, later.linked.single().later)
    }

    @Test
    fun theNextOccurrenceIsTheEarliestEventEvenIfALaterOneRingsFirst() {
        // Tomorrow's 10:00 standup has no advance; a later one moved to 11:00 rings two hours early.
        val tenNoAdvance = standup.copy(fire = standup.start, leadSeconds = 0)
        val elevenEarly =
            standup.copy(
                id = "standup-moved",
                start = now + 11 * hour,
                slot = now + 11 * hour,
                fire = now + 9 * hour,
                leadSeconds = 7200,
            )
        val series = eventGroups(listOf(elevenEarly, tenNoAdvance), setOf("studio")).linked.single()
        assertEquals(tenNoAdvance.start, series.start)
        assertEquals(listOf(tenNoAdvance), series.rows)
        assertEquals(1, series.later)
    }

    @Test
    fun alarmsWhoseEventOrCalendarIsGoneStayVisible() {
        val removed = dentist.copy(missingSince = now)
        val groups = eventGroups(listOf(standup, removed), setOf("studio"))
        assertEquals(listOf(standup), groups.linked.single().rows)
        assertEquals(listOf(removed), groups.unlinked)
        val disconnected = eventGroups(listOf(standup, dentist), setOf("studio"))
        assertEquals(listOf(dentist), disconnected.unlinked)
    }

    @Test
    fun theSameEventIdInTwoCalendarsStaysSeparate() {
        val copy = standup.copy(id = "standup-home", source = "home")
        val groups = eventGroups(listOf(standup, copy), setOf("studio", "home"))
        assertEquals(2, groups.linked.size)
    }
}
