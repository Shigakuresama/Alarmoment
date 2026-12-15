package app.bridgealarm

import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class DeliveryPolicyTest {
    private val now = Instant.parse("2026-12-13T09:00:00Z").toEpochMilli() // Sunday

    private fun personal(n: Int) = Alarm("p$n", "Wake", now + 600000L + n, Task.PHRASE)

    @Test
    fun selectsTheEarliest127Through129AndPromotesOnCancellation() {
        for (size in 127..129) {
            val queue = selectPhoneAlarms((1..size).map(::personal).reversed(), now)
            assertEquals(minOf(size, 128), queue.selected.size)
            assertEquals(maxOf(size - 128, 0), queue.waiting.size)
        }
        val shared = personal(0).copy(id = "shared", source = "group:test", fire = now + 300000)
        val rows = (1..128).map(::personal) + shared
        val queue = selectPhoneAlarms(rows, now)
        assertEquals(shared, queue.selected.first())
        assertEquals("p128", queue.waiting.single().id)
        val cancelled = rows.map { if (it == shared) it.copy(state = State.CANCELLED) else it }
        assertEquals("p128", selectPhoneAlarms(cancelled, now).selected.last().id)
    }

    @Test
    fun ordersTiesAndNeverSelectsInactiveOrExpiredRows() {
        val base = personal(1)
        val rows =
            listOf(
                base.copy(id = "a", source = "group:x"),
                base.copy(id = "z"),
                base.copy(id = "b"),
                base.copy(id = "past", fire = now - MISSED_AFTER_MS - 1),
                base.copy(id = "ring", state = State.RINGING),
                base.copy(state = State.PAUSED),
            )
        assertEquals(listOf("b", "z", "a"), selectPhoneAlarms(rows, now).selected.map { it.id })
    }

    @Test
    fun unchangedWeekdaysKeepTheSkippedMondayAndOffState() {
        val zone = ZoneOffset.UTC
        val monday = nextForDays(31, "08:00", now, zone)
        val base =
            Alarm("repeat", "Wake", monday, Task.PHRASE, daily = true, days = 31, clock = "08:00")
        val skip = checkNotNull(base.skipOnce(now, zone))
        val edited =
            manualTiming(skip, "08:00", 31, now, zone)
                .applyTo(skip.copy(title = "School", sound = "morning"), paused = true)
        assertEquals(State.PAUSED, edited.state)
        assertEquals(monday.localDay(zone), edited.skippedDay)
        assertEquals(monday + 86400000, edited.resumed(now, zone).fire)
        assertEquals(0L, manualTiming(edited, "08:01", 31, now, zone).skippedDay)
        assertEquals(0L, manualTiming(edited, "08:00", 127, now, zone).skippedDay)
    }

    @Test
    fun renamingDoesNotCancelAnActiveSnooze() {
        val row = personal(1).copy(snoozes = 1, clock = "08:00", fire = now + 120000)
        val timing = manualTiming(row, row.clock, row.days, now, ZoneOffset.UTC)
        assertEquals(row.fire, timing.at)
        assertEquals(1, timing.snoozes)
    }

    @Test
    fun phraseEquivalencePreservesCaseAccentsSpacingAndCursorOffsets() {
        val p = Challenges.create(Task.PHRASE, "Café  mañana")
        assertTrue(p.matches("Cafe\u0301  man\u0303ana"))
        for (input in listOf("Cafe  mañana", "café  mañana", "Café mañana")) assertFalse(
            p.matches(input),
        )
        assertEquals(7, firstDifference("  Cafe\u0301x", "Café"))
        assertEquals(2, firstDifference("🌅ó", "🌅o"))
        assertEquals(0, firstDifference("🌅", "🌆"))
        assertFalse(Puzzle("code", "Café", phrase = false).matches("Cafe\u0301"))
        assertFalse(Puzzle("1 + 1", "2", phrase = false).matches("02"))
    }
}
