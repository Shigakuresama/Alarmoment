package app.bridgealarm

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class WakeTest {
    private val alarm =
        Alarm("id", "Walk", 1000, Task.RANDOM, source = "a", event = "b", state = State.RINGING)
    private val options = WakeOptions()

    @Test
    fun stableChoice() {
        val picks = (1..50).map { alarm.copy(start = it.toLong()).challenge() }.toSet()
        assertEquals(Task.basics.toSet(), picks)
        assertEquals(alarm.challenge(), alarm.copy(snoozes = 1, fire = 6789).challenge())
    }

    @Test
    fun snoozeIsBounded() {
        assertNull(options.defer(alarm.copy(snoozes = 3), 1000))
        assertNull(options.copy(minutes = 0).defer(alarm, 1000))
        assertEquals(301000L, options.defer(alarm, 1000)!!.fire)
    }

    @Test
    fun refreshDoesNotUndoSnooze() {
        val next = options.defer(alarm, 1000)!!.copy(state = State.ARMED)
        val s = Source("a", Mode.TIMED, 0, Task.RANDOM)
        val same = Occurrence("b", 0, "Walk", 1000)
        assertEquals(next, Rules.merge(s, same, next, 1300, "A"))
        assertEquals(
            State.CANCELLED,
            Rules.merge(s, same.copy(excluded = true), next, 1300, "A")!!.state,
        )
        assertEquals(99999L, Rules.merge(s, same.copy(start = 99999), next, 1300, "A")!!.fire)
    }

    @Test
    fun weekendAndWeekday() {
        val friday = Instant.parse("2026-12-11T18:00:00Z").toEpochMilli()
        val la = ZoneId.of("America/Los_Angeles")
        assertEquals(
            Instant.parse("2026-12-12T15:00:00Z").toEpochMilli(),
            Pattern.WEEKEND.next("07:00", friday, la),
        )
        assertEquals(
            Instant.parse("2026-12-14T15:00:00Z").toEpochMilli(),
            Pattern.WEEKDAYS.next("07:00", friday, la),
        )
    }
}
