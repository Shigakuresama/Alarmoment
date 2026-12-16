package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class TipCadenceTest {
    private val hour = 3600000L
    private val start = 1000 * hour
    private val later =
        Alarm("morning", "Wake up", start + 2 * hour, Task.CODE, state = State.ARMED)
    private val home = ViewData(listOf(later), ready = true)

    @Test
    fun fourthSpacedVisitShowsOneTipThenWaitsAtLeastAWeek() {
        var state = TipCadence()
        repeat(3) {
            val at = start + it * 3 * hour
            val updated = state.visit(at)
            assertNull(state.offered(updated))
            assertEquals(updated, updated.visit(at + hour))
            state = updated
        }
        val fourth = start + 9 * hour
        val first = state.visit(fourth)
        assertEquals(OpeningTip.PRACTICE, state.offered(first))
        state = first
        for (day in 1..6) {
            val updated = state.visit(fourth + day * 24 * hour)
            assertNull(state.offered(updated))
            state = updated
        }
        val after = state.visit(fourth + 7 * 24 * hour)
        assertEquals(OpeningTip.GRADUAL, state.offered(after))
        assertEquals(after, after.visit(after.lastVisit))
        assertNull(after.offered(after.visit(start)))
    }

    @Test
    fun blockedOrUrgentSchedulesAlwaysWinOverSuggestions() {
        assertTrue(home.freeForTip(start))
        assertFalse(home.copy(ready = false).freeForTip(start))
        assertFalse(home.copy(error = "Offline").freeForTip(start))
        assertFalse(home.copy(alarms = emptyList()).freeForTip(start))
        for (issue in
            listOf(
                later.copy(state = State.RINGING),
                later.copy(id = TEST_ALARM_ID, state = State.DONE),
                later.copy(id = TEST_ALARM_ID, state = State.ARMED),
                later.copy(state = State.QUEUED),
                later.copy(state = State.ERROR),
                later.copy(fire = start + 1200000L),
                later.copy(fire = start - 1),
                later.copy(snoozes = 1),
            )) {
            assertFalse(home.copy(alarms = listOf(later, issue)).freeForTip(start))
        }
        assertFalse(home.copy(alarms = listOf(later.copy(state = State.PAUSED))).freeForTip(start))
    }

    @Test
    fun tipsOnlyPointToOfflineFeatures() {
        val destinations = OpeningTip.entries.map { it.page }
        assertEquals(destinations.size, destinations.distinct().size)
        assertTrue(
            destinations.all {
                it in
                    setOf(
                        Destination.CHALLENGES,
                        Destination.FACE,
                        Destination.SOUNDS,
                        Destination.ASSISTANT,
                        Destination.BUBBLES,
                    )
            },
        )
        var history = TipCadence()
        val shown = mutableListOf<OpeningTip>()
        repeat(24) { index ->
            val next = history.visit(start + index * 48 * hour)
            history.offered(next)?.let(shown::add)
            history = next
        }
        assertEquals(OpeningTip.entries + OpeningTip.PRACTICE, shown)
    }
}
