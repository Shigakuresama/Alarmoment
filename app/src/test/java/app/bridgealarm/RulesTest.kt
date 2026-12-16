package app.bridgealarm

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class RulesTest {
    val source = Source("a", Mode.TIMED, 0, Task.PHRASE)
    val event = Occurrence("evt", 0, "Morning walk", 10000000)
    val alarm = Rules.merge(source, event, null, 1, "Hello")!!.copy(state = State.ARMED, armed = 12)

    @Test
    fun idempotent() {
        assertEquals(alarm, Rules.merge(source, event, alarm, 2, "Hello"))
    }

    @Test
    fun move() {
        val moved = Rules.merge(source, event.copy(start = 9000000), alarm, 3, "Hello")!!
        assertEquals(alarm.id, moved.id)
        assertEquals(State.DETECTED, moved.state)
        assertEquals(9000000L, moved.fire)
    }

    @Test
    fun cancelled() {
        assertEquals(
            State.CANCELLED,
            Rules.merge(source, event.copy(excluded = true), alarm, 2, "Hello")?.state,
        )
    }

    @Test
    fun restoringCancelledOccurrenceStartsANewMeasurement() {
        val cancelled = alarm.copy(state = State.CANCELLED)
        val restored = Rules.merge(source, event, cancelled, 850, "Hi")!!
        assertEquals(alarm.id, restored.id)
        assertEquals(850L, restored.detected)
        assertEquals(0L, restored.armed)
        assertEquals(State.DETECTED, restored.state)
    }

    @Test
    fun prefix() {
        for (s in
            listOf(
                "Alarma Reto Despertar",
                "Bridge Alarm: wake",
                "  bridge alarm – walk",
            )) assertTrue(Rules.accepts(Mode.PREFIX, s))
        for (s in
            listOf("Bridge Alarms", "My Bridge Alarm", "Alarma Retoño", "Lecture")) assertFalse(
            Rules.accepts(Mode.PREFIX, s),
        )
    }

    @Test
    fun exclude() {
        assertEquals(
            State.SKIP,
            Rules.merge(source, event, alarm.copy(custom = true, state = State.SKIP), 3, "Hi")
                ?.state,
        )
    }

    @Test
    fun additionalCalendarsNeverRequireAPurchase() {
        val sources = (1..15).map { Source("calendar-$it", Mode.TIMED, 0, Task.MATH) }
        for (access in Access.entries) {
            assertTrue(sources.all { Policy.canConfigure(access, it, null) })
            assertTrue(
                sources.all { Policy.canConfigure(access, it.copy(leadSeconds = 15 * 60), it) },
            )
        }
        assertFalse(Policy.canConfigure(Access.FREE, sources[1], sources[0]))
    }

    @Test
    fun challenge() {
        Task.entries
            .flatMap { it.stages() }
            .filter { it in Task.basics }
            .forEach {
                val puzzle = Challenges.create(it, "Hello")
                assertFalse(puzzle.matches("wrong"))
                assertTrue(puzzle.matches(puzzle.answer))
            }
    }

    @Test
    fun dst() {
        val zone = ZoneId.of("America/Los_Angeles")
        val morning = Instant.parse("2027-03-13T15:00:01Z")
        assertEquals(
            Instant.parse("2027-03-14T14:00:00Z").toEpochMilli(),
            nextDayTime("07:00", morning.toEpochMilli(), zone),
        )
    }
}
