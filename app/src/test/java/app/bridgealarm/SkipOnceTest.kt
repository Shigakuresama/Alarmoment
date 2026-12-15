package app.bridgealarm

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class SkipOnceTest {
    val zone = ZoneId.of("America/Los_Angeles")
    val now = Instant.parse("2026-03-06T12:00:00Z").toEpochMilli()
    val clock = "07:30"
    val start = Pattern.WEEKDAYS.next(clock, now, zone)
    val alarm =
        Alarm(
            "repeat",
            "Run",
            start,
            Task.MATH,
            daily = true,
            clock = clock,
            days = 31,
            state = State.ARMED,
        )

    @Test
    fun fridayCanBeSkippedAcrossSpringForwardAndUndone() {
        val skip = alarm.skipOnce(now, zone)!!
        assertEquals(Instant.parse("2026-03-09T14:30:00Z").toEpochMilli(), skip.fire)
        assertEquals(skip.fire, skip.nextLocal(now + 1000, zone))
        assertTrue(skip.canUndoSkip(now, zone))
        assertEquals(alarm.fire, skip.skipOnce(now + 1500, zone)!!.fire)
        assertFalse(skip.canUndoSkip(start + 5, zone))
    }

    @Test
    fun skipOnlyAppliesToScheduledManualRepeats() {
        assertNull(alarm.copy(daily = false).skipOnce(now, zone))
        assertNull(alarm.copy(source = "work").skipOnce(now, zone))
        assertNull(alarm.copy(snoozes = 1).skipOnce(now, zone))
        assertNull(alarm.copy(state = State.RINGING).skipOnce(now, zone))
    }
}
