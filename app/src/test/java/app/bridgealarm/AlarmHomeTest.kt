package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class AlarmHomeTest {
    private val six = Alarm("early", "First", 6 * 3600000L, Task.MATH, state = State.ERROR)
    private val seven = Alarm("scheduled", "Second", 7 * 3600000L, Task.CODE, state = State.ARMED)

    @Test
    fun earlyFailureIsVisibleAndOnlyTheLaterConfirmedAlarmGetsTheHeadline() {
        val home = homeSchedule(listOf(seven, six))
        assertEquals(seven, home.next)
        assertEquals(listOf(six), home.attention)
        assertTrue(home.later.isEmpty())
        val pending = homeSchedule(listOf(six, seven.copy(state = State.QUEUED)))
        assertNull(pending.next)
        assertFalse(pending.empty)
        assertTrue(pending.later.isEmpty())
        assertEquals(2, pending.attention.size)
    }

    @Test
    fun aBusyCalendarNeverHidesAReusableAlarmOrOffersTheSoundTestForEditing() {
        val personal = seven.copy(state = State.DONE, clock = "07:00")
        val test = personal.copy(id = TEST_ALARM_ID)
        val entries =
            (1..9).map {
                personal.copy(id = "event $it", source = "calendar", fire = seven.fire + it)
            }
        val recent = (entries + test + personal).recentAlarms()
        assertEquals(entries.takeLast(5).reversed() + personal, recent)
        assertEquals(listOf(personal), recent.filter { it.reusable })
        assertFalse(test.editableFor(test.fire))
    }

    @Test
    fun onlyTheOccurrenceExplicitlySelectedInRecentCanBeScheduledAgain() {
        val ended = seven.copy(state = State.MISSED, clock = "07:00")
        assertFalse(ended.editableFor(null))
        assertFalse(ended.editableFor(ended.fire + 1))
        assertTrue(ended.editableFor(ended.fire))
        for (state in State.entries - State.DONE - State.MISSED) {
            assertFalse(ended.copy(state = state).editableFor(ended.fire))
        }
        assertFalse(ended.copy(source = "group:example").editableFor(ended.fire))
        assertFalse(ended.copy(source = "calendar").editableFor(ended.fire))
    }

    @Test
    fun featuredTimeAppearsOnceAndLaterDatesStayCollapsed() {
        val first = seven.copy(source = "group:friends", event = "early/2026-12-17")
        val later =
            first.copy(id = "repeat", event = "early/2026-12-18", fire = first.fire + 86400000)
        val home = homeSchedule(listOf(later, six, first))
        assertEquals(first, home.next)
        assertEquals(listOf(later), home.later)
        assertTrue(home.summary.isEmpty())
        assertEquals(1, home.hiddenDates)
        assertFalse(home.empty)
        val single = homeSchedule(listOf(seven))
        assertEquals(seven, single.next)
        assertTrue(single.later.isEmpty())
        assertFalse(single.empty)
        assertTrue(homeSchedule(emptyList()).empty)
    }

    @Test
    fun everyAlarmHasOnePlaceWhenOnlySomeTimesAreConfirmed() {
        val laterFailure = six.copy(id = "later", fire = seven.fire + 60000)
        val rows = listOf(six, seven, laterFailure)
        val home = homeSchedule(rows.reversed())
        assertEquals(listOf(six), home.attention)
        assertEquals(seven, home.next)
        assertEquals(listOf(laterFailure), home.summary)
        assertEquals(rows, home.attention + listOfNotNull(home.next) + home.later)
    }

    @Test
    fun staleNotificationOnlyShowsCurrentRowsAndNeverReinstatesTheOldTime() {
        val moved = seven.copy(fire = seven.fire + 60000L)
        assertEquals(
            listOf(six, moved),
            currentReceipt(listOf(seven.id, "gone", six.id, seven.id), listOf(moved, six)),
        )
        val cancelled = moved.copy(state = State.CANCELLED)
        assertEquals(listOf(cancelled), currentReceipt(listOf(seven.id), listOf(cancelled)))
        assertNull(homeSchedule(listOf(cancelled)).next)
    }
}
