package app.bridgealarm

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class ScheduleTest {
    private val la = ZoneId.of("America/Los_Angeles")
    private val ny = ZoneId.of("America/New_York")
    private val monday = Instant.parse("2026-12-14T16:00:00Z").toEpochMilli()
    private val pattern = DayOfWeek.MONDAY.bit() or DayOfWeek.WEDNESDAY.bit()
    private val saved =
        Alarm(
            "manual",
            "Training",
            monday,
            Task.CODE,
            state = State.PAUSED,
            daily = true,
            days = pattern,
            clock = "07:00",
            snoozes = 1,
            armed = 12,
            detected = 11,
        )

    @Test
    fun resumeUsingCurrentTimeZone() {
        assertFalse(saved.active)
        assertEquals(Pattern.CUSTOM, saved.pattern())
        val a = saved.resumed(monday, ny)
        assertEquals(Instant.parse("2026-12-16T12:00:00Z").toEpochMilli(), a.fire)
        assertEquals(
            Instant.parse("2026-12-16T15:00:00Z").toEpochMilli(),
            saved.resumed(monday, la).fire,
        )
        assertEquals(saved.id, a.id)
        assertEquals(saved.task, a.task)
        assertEquals(0L, a.armed)
        assertEquals(0, a.snoozes)
        assertEquals(State.DETECTED, a.state)
    }

    @Test
    fun aSingleWeekdayMovesSevenDaysAtEquality() {
        assertEquals(
            Instant.parse("2026-12-21T16:00:00Z").toEpochMilli(),
            nextForDays(DayOfWeek.MONDAY.bit(), "08:00", monday, la),
        )
    }

    @Test
    fun eachWeeklyMaskPicksTheFirstValidDay() {
        for (mask in 1..127) {
            val candidate = nextForDays(mask, "07:00", monday, la)
            val start = Instant.ofEpochMilli(monday).atZone(la).toLocalDate()
            val expected = (1L..7L).map(start::plusDays).first { it.dayOfWeek.bit() and mask != 0 }
            assertEquals(expected.atTime(7, 0).atZone(la).toInstant().toEpochMilli(), candidate)
        }
    }

    @Test
    fun daylightSavingGapAndOverlap() {
        val beforeGap = Instant.parse("2027-03-14T08:00:00Z").toEpochMilli()
        val gap = nextForDays(127, "02:30", beforeGap, la)
        assertEquals(Instant.parse("2027-03-14T10:30:00Z").toEpochMilli(), gap)
        val firstOccurrence = Instant.parse("2027-11-07T08:30:00Z").toEpochMilli()
        val tomorrow = nextForDays(127, "01:30", firstOccurrence, la)
        assertEquals(Instant.parse("2027-11-08T09:30:00Z").toEpochMilli(), tomorrow)
    }

    @Test
    fun pickedEventsDoNotReactivateWhenReplayed() {
        val s = Source("a", Mode.SELECT, 5 * 60, Task.RANDOM)
        val event = Occurrence("b", 0, "Talk", monday)
        val excluded = Rules.merge(s, event, null, 1, "hi")!!
        assertEquals(State.SKIP, excluded.state)
        val picked = excluded.copy(state = State.ARMED, custom = true)
        assertEquals(picked, Rules.merge(s, event, picked, 2, "hi"))
        val skipped = picked.copy(state = State.SKIP)
        assertEquals(
            State.SKIP,
            Rules.merge(s, event.copy(start = monday + 60000), skipped, 3, "hi")!!.state,
        )
    }

    @Test
    fun localIdentityRekeysWithoutDuplicate() {
        val s = Source("a", Mode.TIMED, 0, Task.PHRASE)
        val event = Occurrence(digest("local:5"), 0, "Run", monday, rowId = 5)
        val a = Rules.merge(s, event, null, 1, "hi")!!.copy(state = State.ARMED, armed = 2)
        val server = event.copy(event = digest("server"))
        val synced = Rules.merge(s, server, a, 3, "hi")!!
        assertEquals(a.id, synced.id)
        assertEquals(State.ARMED, synced.state)
        assertEquals(synced, Rules.merge(s, server, synced, 4, "hi"))
    }
}
