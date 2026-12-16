package app.bridgealarm

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class AlarmConflictTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val monday = LocalDate.of(2026, 12, 14)
    private val target = monday.atTime(0, 10).atZone(zone)
    private val saved =
        Alarm(
            "already",
            "Early shift",
            target.toInstant().toEpochMilli(),
            Task.MATH,
            clock = "00:10",
            leadSeconds = 675,
            daily = true,
            days = 31,
            state = State.ARMED,
        )

    @Test
    fun comparesFireSecondsAcrossMidnightIncludingTheNextWeek() {
        val alarms = listOf(saved)
        assertTrue(alarms.hasPersonalOverlap(saved.fire, zone = zone))
        assertFalse(alarms.hasPersonalOverlap(saved.start, zone = zone))
        assertFalse(alarms.hasPersonalOverlap(saved.fire, saved.id, zone))
        assertFalse(alarms.hasPersonalOverlap(saved.fire + 1000, zone = zone))
        assertFalse(alarms.hasPersonalOverlap(saved.fire - 86400000, zone = zone))
        assertFalse(alarms.hasPersonalOverlap(saved.fire + 5 * 86400000, zone = zone))
        val next = target.plusWeeks(1).minusSeconds(675).toInstant().toEpochMilli()
        assertTrue(alarms.hasPersonalOverlap(next, zone = zone))
        val skip = saved.copy(skippedDay = monday.plusWeeks(1).toEpochDay())
        assertFalse(listOf(skip).hasPersonalOverlap(next, zone = zone))
    }

    @Test
    fun ignoresOtherPeopleCalendarsSilentRowsAndTestAlarms() {
        val others =
            listOf(
                saved.copy(id = TEST_ALARM_ID),
                saved.copy(source = "group:abc"),
                saved.copy(source = "personal-calendar"),
                saved.copy(state = State.QUEUED),
                saved.copy(state = State.PAUSED),
                saved.copy(state = State.DONE),
                saved.copy(state = State.MISSED),
                saved.copy(state = State.ERROR),
            )
        assertFalse(others.hasPersonalOverlap(saved.fire, zone = zone))
        assertTrue(
            (others + saved.copy(fire = saved.fire + 500)).hasPersonalOverlap(
                saved.fire,
                zone = zone,
            ),
        )
    }
}
