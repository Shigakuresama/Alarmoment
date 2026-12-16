package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class EventAlarmEditorTest {
    private val pending =
        Alarm(
            "id",
            "Morning walk",
            300_000L,
            Task.PHRASE,
            source = "river",
            event = "walk",
            state = State.ARMED,
            armed = 20L,
        )

    @Test
    fun secondsAndChallengeOnlyOverrideThisOccurrence() {
        val changed = pending.editEventRule(pending, 45, Task.COMBO, 100L)!!
        assertTrue(changed.custom)
        assertEquals(255_000L, changed.fire)
        assertEquals(Task.COMBO, changed.task)
        assertEquals(0L, changed.armed)
        assertEquals(State.DETECTED, changed.state)
        assertEquals(pending.id, changed.id)
        assertEquals(pending.start, pending.fire)
        val late = pending.editEventRule(pending, 45, Task.MATH, 260_000L)!!
        assertEquals(pending.start, late.fire)
        assertTrue(late.atStartInsteadOfLead)
    }

    @Test
    fun doNotRearmWhenAnEventChangesWhileEditing() {
        val invalid =
            listOf(
                pending.copy(start = 310_000L),
                pending.copy(fire = 280_000L),
                pending.copy(snoozes = 1),
                pending.copy(source = "group:walk"),
                pending.copy(source = ""),
                pending.copy(task = Task.CODE),
                pending.copy(state = State.SKIP),
                pending.copy(state = State.RINGING),
                pending.copy(state = State.DONE),
                pending.copy(state = State.MISSED),
            )
        invalid.forEach { assertNull(it.editEventRule(pending, 45, Task.MATH, 100L)) }
        for (lead in listOf(-1, MAX_ADVANCE_SECONDS + 1)) {
            assertNull(pending.editEventRule(pending, lead, Task.MATH, 100L))
        }
        val alreadyDue = pending.copy(leadSeconds = 120, fire = 180_000L)
        assertNull(alreadyDue.editEventRule(alreadyDue, 0, Task.PHOTO, alreadyDue.fire))
    }
}
