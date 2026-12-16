package app.bridgealarm

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class AlarmAdvanceTest {
    private val utc = ZoneOffset.UTC

    private fun at(text: String) = Instant.parse("2026-12-${text}Z").toEpochMilli()

    private val sunday = at("13T20:00:00")
    private val monday = at("14T00:10:00")
    private val early = at("13T23:09:45")
    private val wake =
        Alarm(
            "early",
            "Walk",
            monday,
            Task.MATH,
            daily = true,
            days = 31,
            clock = "00:10",
            leadSeconds = 3615,
            state = State.ARMED,
        )

    @Test
    fun hoursMinutesAndSecondsHaveOneReadableMeaning() {
        assertEquals(0, advanceSeconds("", "", ""))
        assertEquals(9, advanceSeconds("", "00", "09"))
        assertEquals(3930, advanceSeconds("1", "05", "30"))
        assertEquals("1 h 5 min 30 s", advanceLabel(3930))
        assertEquals("45 s", advanceLabel(45))
        assertEquals("30 min", advanceLabel(1800))
        assertEquals(MAX_ADVANCE_SECONDS, advanceSeconds("23", "59", "59"))
        assertNull(advanceSeconds("24", "", ""))
        assertNull(advanceSeconds("1", "60", ""))
        assertNull(advanceSeconds("", "", "60"))
        assertNull(advanceSeconds("", "-2", ""))
        assertNull(advanceSeconds("xx", "30", ""))
        assertNull(advanceSeconds("+1", "30", ""))
        assertEquals("Under 1 min", remainingText(early, early - 45000))
    }

    @Test
    fun skipRenameAndUndoUseTheChosenWeekdayAcrossMidnight() {
        assertEquals(early, wake.fire)
        assertEquals(early, wake.nextLocal(sunday, utc))
        val skip = checkNotNull(wake.skipOnce(sunday, utc))
        assertEquals(monday.localDay(utc), skip.skippedDay)
        assertEquals(early + 86400000, skip.fire)
        assertEquals(monday + 86400000, skip.start)
        assertTrue(skip.canUndoSkip(sunday, utc))
        assertFalse(skip.canUndoSkip(early, utc))
        val edited =
            manualTiming(skip, wake.clock, wake.days, sunday, utc)
                .applyTo(skip.copy(title = "Trail"), paused = true)
        assertEquals(skip.fire, edited.fire)
        assertEquals(skip.start, edited.start)
        val undo = checkNotNull(edited.resumed(sunday, utc).skipOnce(sunday, utc))
        assertEquals(wake.start, undo.start)
        assertEquals(wake.fire, undo.fire)
        assertEquals(0L, undo.skippedDay)
    }

    @Test
    fun aCompletedEarlyOccurrenceDoesNotRingAgainAtItsTarget() {
        for (now in listOf(early, early + 1, monday - 1, monday, monday + 1)) {
            val at = wake.nextLocal(now, utc)
            assertEquals(early + 86_400_000L, at)
            assertEquals(monday + 86_400_000L, wake.rearmedAt(at).start)
            assertEquals(
                at,
                manualTiming(
                        null,
                        wake.clock,
                        wake.days,
                        now,
                        utc,
                        leadSeconds = wake.leadSeconds,
                    )
                    .at,
            )
        }
    }

    @Test
    fun explicitDatesStayExpiredEvenIfTheTargetIsStillAhead() {
        val timing =
            manualTiming(
                null,
                "00:10",
                0,
                early + 1000,
                utc,
                scheduledDay = monday.localDay(utc),
                leadSeconds = 3615,
            )
        assertEquals(early, timing.at)
        assertTrue(timing.at < early + 1000)
    }

    @Test
    fun aRenameKeepsSnoozeAndTheFollowingAlarmReturnsToTheOriginalClock() {
        val snooze = checkNotNull(WakeOptions().defer(wake.copy(state = State.RINGING), early))
        val result =
            manualTiming(snooze, wake.clock, wake.days, early + 1000, utc)
                .applyTo(snooze.copy(title = "Letter"), false)
        assertEquals(1, result.snoozes)
        assertEquals(monday, result.start)
        assertEquals(early + 300000L, result.fire)
        assertEquals(early + 86_400_000L, result.nextLocal(result.fire, utc))
    }

    @Test
    fun actualElapsedSecondsSurviveTheDaylightSavingGapAndFold() {
        val la = ZoneId.of("America/Los_Angeles")
        for (date in listOf("2027-03-14", "2027-11-07")) {
            val target = LocalDate.parse(date).atTime(3, 15).atZone(la).toInstant().toEpochMilli()
            val row = wake.copy(days = 127, clock = "03:15", leadSeconds = 7235)
            val fire = row.nextLocal(target - 3 * 3600000L, la)
            assertEquals(target - 7235_000L, fire)
            assertEquals(target, row.rearmedAt(fire).start)
        }
    }

    @Test
    fun aCalendarMoveRestoresTheExactLeadWithoutReplayingAnAnsweredEvent() {
        val src = Source("a", Mode.TIMED, 42, Task.MATH)
        val event = Occurrence("x", 0, "Meet", monday)
        val scheduled =
            checkNotNull(Rules.merge(src, event, null, sunday, "Answer"))
                .copy(state = State.ARMED, armed = sunday)
        assertEquals(monday - 42000L, scheduled.fire)
        assertEquals(scheduled, Rules.merge(src, event, scheduled, scheduled.fire, "Answer"))
        val late = checkNotNull(Rules.merge(src, event, null, monday - 20000, "Answer"))
        assertTrue(late.atStartInsteadOfLead)
        val moved =
            checkNotNull(
                Rules.merge(
                    src,
                    event.copy(start = monday + 60000),
                    late,
                    monday,
                    "Answer",
                ),
            )
        assertEquals(monday + 18000, moved.fire)
        assertEquals(late.id, moved.id)
        val done = scheduled.copy(state = State.DONE)
        assertEquals(done.copy(armed = 0), Rules.merge(src, event, done, monday, "Answer"))
        val custom = scheduled.copy(custom = true, leadSeconds = 15, fire = monday - 15000)
        assertEquals(custom, Rules.merge(src, event, custom, sunday, "Answer"))
        // A failed source read is omitted entirely from the set of completed reads.
        assertTrue(CalendarPlanner.changes(emptyList(), listOf(scheduled), sunday).isEmpty())
    }
}
