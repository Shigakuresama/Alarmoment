package app.bridgealarm

import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class BubbleQueueTest {
    private val now = Instant.parse("2026-11-23T09:00:00Z").toEpochMilli()
    private val rule =
        BubbleRule(
            "Start a new page",
            from = 0,
            until = 0,
            enabled = true,
            every = 2,
            frequency = BubbleFrequency.FIXED,
            color = BubbleColor.AURORA,
            size = BubbleSize.LARGE,
            effect = BubbleEffect.SHIMMER,
        )
    private val a = BubbleEntry("a", rule, BubbleHistory(now, now - 60000))
    private val b = BubbleEntry("b", rule.copy(text = "Take a break"), BubbleHistory(now))
    private val c = b.copy(id = "c")

    private fun run(items: List<BubbleEntry>, at: Long, canShow: Boolean = true) =
        scheduleBubbles(items, at, canShow, ZoneOffset.UTC)

    @Test
    fun collisionsRotateFairlyWithoutShowingTwoAtOnce() {
        val first = run(listOf(a, b, c), now)
        assertEquals("b", first.show?.id)
        assertEquals(now, first.entries[1].history.shown)
        assertEquals(0L, first.entries[2].history.shown)
        assertNull(run(first.entries, now + 1).show)
        val second = run(first.entries, now + 12000)
        assertEquals("c", second.show?.id)
        assertEquals("a", run(second.entries, now + 24000).show?.id)
    }

    @Test
    fun lateOrIneligibleSlotsNeverQueueForTheNextUnlock() {
        for ((at, eligible) in listOf(now to false, (now + 6000) to true)) {
            val result = run(listOf(a, b, c), at, eligible)
            assertNull(result.show)
            assertTrue(result.entries.all { it.history.next >= now + 120000 })
            assertNull(run(result.entries, at + 12000).show)
        }
    }

    @Test
    fun stylingDoesNotResetTheOtherReminderOrThisOne() {
        val updated =
            a.updated(rule.copy(color = BubbleColor.FOREST, effect = BubbleEffect.PULSE), now - 500)
        assertEquals(a.history, updated.history)
        val paused = b.updated(b.rule.copy(enabled = false), now - 500)
        val result = run(listOf(updated, paused), now)
        assertEquals("a", result.show?.id)
        assertEquals(0L, result.entries[1].history.next)
        assertFalse(result.entries[1].active)
    }

    @Test
    fun multipleSchedulesRoundTripWithoutLosingEffects() {
        val items = listOf(a, b, c)
        assertEquals(items, BubbleCodec.read(BubbleCodec.write(items)))
        val backup = BubbleCodec.decode(BubbleCodec.encode(rule))
        assertEquals(rule.copy(enabled = false), backup)
    }

    @Test
    fun collisionsNeverSpillPastTheEndOfActiveHours() {
        val late = now - 2000
        val one = b.copy(history = BubbleHistory(late))
        val two = one.copy(id = "late", rule = rule.copy(from = 8 * 60, until = 9 * 60))
        val result = run(listOf(one, two), late)
        assertEquals(one, result.show)
        assertNull(run(result.entries, late + 12000).show)
        assertTrue(result.entries[1].history.next > now + 20 * 60 * 60 * 1000)
    }
}
