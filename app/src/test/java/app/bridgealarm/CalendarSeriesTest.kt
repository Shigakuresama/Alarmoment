package app.bridgealarm

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class CalendarSeriesTest {
    private fun time(value: String) = Instant.parse(value).toEpochMilli()

    private val now = time("2026-03-06T12:00:00Z")
    private val oldStart = time("2026-03-07T16:00:00Z")
    private val newStart = time("2026-03-07T15:45:00Z")
    private val later = time("2026-03-08T15:00:00Z")
    private val moved = time("2026-03-08T14:45:00Z")
    private val zone = "America/Los_Angeles"
    private val daily = "FREQ=DAILY;COUNT=3"
    private val event = CalendarSeries(newStart, daily, "", "", "", zone)
    private val saved =
        Alarm(
            "saved",
            "Class",
            later,
            Task.MATH,
            source = "school",
            event = "lesson",
            slot = later,
            state = State.QUEUED,
            series = digest("$oldStart|$daily||||$zone"),
        )
    private val end = time("2026-04-10T00:00:00Z")

    @Test
    fun movesOnlyKnownDaysInTheCalendarTimeZoneAcrossDaylightSaving() {
        assertEquals(digest("$newStart|$daily||||$zone"), event.signature)
        assertEquals(listOf(moved), event.confirmedDates(listOf(saved, saved), now, end))
        assertTrue(event.confirmedDates(listOf(saved), moved + 1, end).isEmpty())
        assertTrue(event.confirmedDates(listOf(saved), now, moved - 1).isEmpty())
        assertTrue(event.confirmedDates(emptyList(), now, end).isEmpty())
    }

    @Test
    fun neverTreatAChangeOfDateTimeZoneOrRuleAsJustAClockEdit() {
        val before = listOf(saved)
        for (different in
            listOf(
                CalendarSeries(newStart + 86400000L, daily, "", "", "", zone),
                CalendarSeries(newStart, daily, "", "", "", "UTC"),
                CalendarSeries(newStart, daily, "", "", "", "Not-a-time-zone"),
                CalendarSeries(newStart, "FREQ=DAILY;COUNT=1", "", "", "", zone),
                CalendarSeries(newStart, "FREQ=WEEKLY", "", "", "", zone),
            )) assertTrue(different.confirmedDates(before, now, end).isEmpty())
    }

    @Test
    fun declineRulesWithExceptionsExtraDatesOrOtherConstraintsEvenIfTheFingerprintMatches() {
        for (series in
            listOf(
                CalendarSeries(newStart, daily, "20260309T071500", "", "", zone),
                CalendarSeries(newStart, daily, "", "20260309T071500", "", zone),
                CalendarSeries(newStart, daily, "", "", "FREQ=WEEKLY", zone),
                CalendarSeries(newStart, "FREQ=DAILY;BYDAY=MO", "", "", "", zone),
                CalendarSeries(newStart, "FREQ=DAILY;UNTIL=20260310T000000Z", "", "", "", zone),
            )) {
            val current = saved.copy(start = moved, slot = moved, series = series.signature)
            assertTrue(series.confirmedDates(listOf(current), now, end).isEmpty())
        }
    }

    @Test
    fun ignoreExplicitOverridesAndInactiveDates() {
        val other =
            listOf(
                saved.copy(state = State.SKIP, custom = true),
                saved.copy(state = State.CANCELLED),
                saved.copy(state = State.DONE),
                saved.copy(state = State.RINGING),
                saved.copy(snoozes = 1),
                saved.copy(custom = true),
                saved.copy(start = later + 60000),
            )
        assertTrue(event.confirmedDates(other, now, end).isEmpty())
    }

    @Test
    fun aMissingOrAmbiguousWallTimeIsNeverGuessed() {
        // 02:30 is missing in March. 01:30 happens twice in November.
        val gap = CalendarSeries(time("2026-03-07T10:30:00Z"), daily, "", "", "", zone)
        assertTrue(gap.confirmedDates(listOf(saved), now, end).isEmpty())
        val fold = CalendarSeries(time("2026-10-31T08:30:00Z"), daily, "", "", "", zone)
        val sat = time("2026-10-31T15:00:00Z")
        val sun = time("2026-11-01T16:00:00Z")
        val previous = saved.copy(start = sun, slot = sun, series = digest("$sat|$daily||||$zone"))
        assertTrue(fold.confirmedDates(listOf(previous), sat, sun).isEmpty())
    }
}
