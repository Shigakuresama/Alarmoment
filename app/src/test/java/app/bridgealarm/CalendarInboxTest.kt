package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class CalendarInboxTest {
    private val q = CalendarInbox()
    private val a = Alarm("id", "Practice", 20_000, Task.PHRASE, state = State.ARMED, source = "a")
    private val suggestion =
        CalendarBatch(90, changes = listOf(CalendarChange(a, a.copy(state = State.CANCELLED))))

    @Test
    fun oldReadCannotCancelSnoozedSolvedRingingOrEdited() {
        assertTrue(suggestion.matches(listOf(a)))
        for (recent in
            listOf(
                a.copy(state = State.RINGING),
                a.copy(state = State.DONE),
                a.copy(snoozes = 1, fire = 88_000),
                a.copy(custom = true, task = Task.MATH),
                a.copy(state = State.SKIP),
            )) {
            assertFalse(suggestion.matches(listOf(recent)))
        }
        assertFalse(suggestion.matches(emptyList()))
        assertTrue(suggestion.matches(listOf(a, a.copy(id = "unrelated"))))
    }

    @Test
    fun overlappingProvidersNeverDuplicateAnInsertion() {
        val new = CalendarBatch(1, changes = listOf(CalendarChange(null, a)))
        assertFalse(new.matches(listOf(a)))
        assertTrue(new.matches(emptyList()))
    }

    @Test
    fun backgroundStormCollapsesIntoOneFollowupAndEveryJobFinishesOnce() {
        var callbacks = 0
        val done = {
            callbacks++
            Unit
        }
        q.add(ScanRequest(completions = listOf(done)))
        val head = q.next()!!
        repeat(200) { i -> q.add(ScanRequest(i == 1, i == 1, completions = listOf(done))) }
        assertNull(q.next())
        head.finish()
        q.finished()
        val tail = q.next()!!
        assertTrue(tail.askAdapter && tail.manual)
        tail.finish()
        q.finished()
        assertNull(q.next())
        assertEquals(201, callbacks)
    }

    @Test
    fun explicitSelectionsPreserveOrderDuringRetry() {
        val first = ScanRequest(selection = EventSelection("c", EventKey("a", 0)))
        val next = ScanRequest(selection = EventSelection("c", EventKey("b", 0)))
        q.add(first)
        assertEquals(first, q.next())
        q.add(next)
        q.retry(first)
        q.finished()
        assertEquals(first, q.next())
        q.finished()
        assertEquals(next, q.next())
    }
}
