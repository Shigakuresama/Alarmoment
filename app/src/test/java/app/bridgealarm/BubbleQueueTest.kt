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
            a.updated(
                rule.copy(
                    color = BubbleColor.FOREST,
                    effect = BubbleEffect.PULSE,
                    textOpacity = 45,
                    speedPercent = 175,
                ),
                now - 500,
            )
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
    fun aSlowReminderLeavesRoomForBothSimultaneousAndApproachingReminders() {
        val slow = b.copy(rule = b.rule.copy(speedPercent = 50))
        val later = c.copy(history = BubbleHistory(now + 3000))
        val first = run(listOf(slow, a, later), now)
        assertEquals(slow, first.show)
        assertNull(run(first.entries, now + 12_000).show)
        val second = run(first.entries, now + 21_000)
        assertEquals("a", second.show?.id)
        assertEquals("c", run(second.entries, now + 33_000).show?.id)
        assertNull(run(first.entries, now + 21_000, false).show)
        assertNull(run(first.entries, now + 28_000).show)
    }

    @Test
    fun returningBetweenTheOriginalAndReservedTimesSkipsTheMissedCue() {
        val later = c.copy(history = BubbleHistory(now + 3_000))
        for (speed in listOf(50, 100, 200)) {
            val leader = b.copy(rule = b.rule.copy(speedPercent = speed))
            val first = run(listOf(leader, later), now)
            val reserved = first.entries.last().history.next
            assertTrue(reserved > now + 10_000)
            // Resume before the reserved time after the process was reclaimed.
            val restored = BubbleCodec.read(BubbleCodec.write(first.entries))
            val resumed = run(restored, now + 10_000, false)
            val next = resumed.entries.last().history.next
            assertNull(run(resumed.entries, reserved).show)
            assertTrue(next >= now + 120_000)
            assertEquals(later.id, run(resumed.entries, next).show?.id)
        }
    }

    @Test
    fun returningBeforeTheOriginalTimeKeepsTheUpcomingCue() {
        val later = c.copy(history = BubbleHistory(now + 3_000))
        val first = run(listOf(b, later), now)
        val resumed = run(first.entries, now + 2_000, false)
        assertEquals(first.entries, resumed.entries)
        assertEquals(later.id, run(resumed.entries, now + 12_000).show?.id)
    }

    @Test
    fun checkTheOriginalTimeThenWaitForTheFreeSlotWhileStillInUse() {
        val later = c.copy(history = BubbleHistory(now + 3_000))
        val first = run(listOf(b, later), now)
        val waiting = first.entries.last()
        assertEquals(now + 3_000, waiting.history.checkAt)
        val styled = waiting.updated(later.rule.copy(textOpacity = 35), now + 2_000)
        assertEquals(waiting.history, styled.history)
        val checked = run(listOf(first.entries.first(), styled), now + 3_000)
        assertNull(checked.show)
        assertEquals(now + 12_000, checked.entries.last().history.checkAt)
        assertEquals(35, run(checked.entries, now + 12_000).show?.rule?.textOpacity)
        assertEquals(0L, waiting.updated(later.rule.copy(enabled = false), now).history.checkAt)
    }

    @Test
    fun anArchiveWithoutReservationTimesKeepsTheExistingSchedule() {
        val archive = org.json.JSONArray(BubbleCodec.write(listOf(a)))
        archive.getJSONObject(0).remove("reservedFrom")
        val restored = BubbleCodec.read(archive.toString()).single()
        assertEquals(a, restored)
        assertEquals(now, restored.history.checkAt)
    }

    @Test
    fun anUpcomingReminderCannotBePushedIntoQuietHours() {
        val start = now - 15_000
        val slow = b.copy(rule = b.rule.copy(speedPercent = 50), history = BubbleHistory(start))
        val near =
            c.copy(
                rule = c.rule.copy(from = 8 * 60, until = 9 * 60),
                history = BubbleHistory(start + 2_000),
            )
        val first = run(listOf(slow, near), start)
        assertEquals(slow, first.show)
        assertTrue(first.entries.last().history.next > now + 20 * 60 * 60 * 1000)
    }

    @Test
    fun newVisualSettingsSurviveIndependentlyAndOldRemindersKeepTheirAppearance() {
        val fast = rule.copy(textOpacity = 20, speedPercent = 200)
        val slow = rule.copy(opacity = 25, textOpacity = 80, speedPercent = 50)
        assertEquals(4500, fast.travelMillis)
        assertEquals(18000, slow.travelMillis)
        assertEquals(3600, fast.cycleMillis)
        assertEquals(14400, slow.cycleMillis)
        // Text saved below the 70 % floor keeps its value but is drawn at the floor.
        assertEquals(20, fast.textOpacity)
        assertTrue(fast.valid)
        assertEquals(.7f, fast.textAlpha, .001f)
        assertEquals(.8f, slow.textAlpha, .001f)
        assertEquals(25, slow.opacity)
        val items = listOf(a.copy(rule = fast), b.copy(rule = slow))
        assertEquals(items, BubbleCodec.read(BubbleCodec.write(items)))
        val old =
            BubbleCodec.encode(rule).apply {
                remove("textOpacity")
                remove("speedPercent")
            }
        assertEquals(rule, BubbleCodec.decode(old, enabled = true))
        assertEquals(9000, rule.travelMillis)
        assertEquals(1f, rule.textAlpha, .001f)
        val invalid = old.put("speedPercent", 0).put("textOpacity", 150)
        assertEquals(rule, BubbleCodec.decode(invalid, enabled = true))
        assertFalse(rule.copy(speedPercent = 0).valid)
        assertFalse(rule.copy(textOpacity = 0).valid)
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
