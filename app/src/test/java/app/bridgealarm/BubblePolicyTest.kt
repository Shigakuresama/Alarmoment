package app.bridgealarm

import java.time.Instant
import java.time.ZoneId
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class BubblePolicyTest {
    private val zone = ZoneId.of("UTC")
    private val now = Instant.parse("2026-12-15T11:00:00Z").toEpochMilli()
    private val rule = BubbleRule(text = "Stretch", enabled = true)
    private val due = BubbleHistory(now)

    private fun tick(
        r: BubbleRule = rule,
        old: BubbleHistory = due,
        at: Long = now,
        ok: Boolean = true,
        seed: Int = 4,
    ) = BubblePolicy.evaluate(r, old, at, ok, zone, Random(seed))

    @Test
    fun noReplayWhenUnavailableOrMissed() {
        assertFalse(tick(ok = false).show)
        assertFalse(tick(at = now + 6000).show)
        assertFalse(tick(r = rule.copy(enabled = false)).show)
        assertFalse(tick(r = rule.copy(text = " ")).show)
        assertTrue(tick().show)
        assertFalse(tick(old = tick().history).show)
        assertTrue(tick(at = now + 6000).history.next > now + 6000)
        assertEquals(0L, tick(rule.copy(enabled = false)).history.next)
    }

    @Test
    fun wholeHoursReadLikeHourlyAlarms() {
        val labels =
            listOf(45, 60, 90, 120, 1440).map {
                rule.copy(frequency = BubbleFrequency.FIXED, every = it).cadence()
            }
        assertEquals(listOf("Every 45 min", "Every hour", "Every 90 min", "Every 2 h", "Every 24 h"), labels)
    }

    @Test
    fun fixedEveryMinuteDoesNotDriftOrHitACap() {
        val r = rule.copy(frequency = BubbleFrequency.FIXED, every = 1)
        var h = tick(r, BubbleHistory()).history
        repeat(50) { index ->
            val expected = now + (index + 1) * 60000
            assertEquals(expected, h.next)
            assertFalse(tick(r, h, expected - 5).show)
            val result = tick(r, h, expected + 1100)
            assertTrue(result.show)
            h = result.history
        }
    }

    @Test
    fun randomResamplesOnlyWhenDueAndHonorsUserBounds() {
        val r = rule.copy(minimum = 2, maximum = 4)
        val gaps = mutableSetOf<Long>()
        var h = due
        repeat(22) { index ->
            val tick = tick(r, h, h.next, seed = index)
            assertTrue(tick.show)
            val gap = tick.history.next - h.next
            assertTrue(gap in 120000..240000)
            gaps.add(gap)
            h = tick.history
            assertEquals(h, tick(r, h, h.next - 5000, seed = 4000).history)
        }
        assertTrue(gaps.size > 5)
    }

    @Test
    fun validationDoesNotApplyHiddenInputs() {
        assertTrue(rule.copy(every = 0).valid)
        assertFalse(rule.copy(minimum = 0).valid)
        assertFalse(rule.copy(minimum = 60).valid)
        assertFalse(rule.copy(minimum = 65).valid)
        assertFalse(rule.copy(maximum = 1441).valid)
        val fixed = rule.copy(frequency = BubbleFrequency.FIXED, minimum = 0, maximum = 0)
        assertTrue(fixed.copy(every = 1440).valid)
        assertFalse(fixed.copy(every = 1441).valid)
        assertFalse(fixed.copy(every = 0).valid)
    }

    @Test
    fun overnightSkipsClosedHoursAndNeverResetsAtMidnight() {
        val overnight =
            rule.copy(from = 22 * 60, until = 6 * 60, frequency = BubbleFrequency.FIXED, every = 10)
        assertTrue(overnight.inWindow(23 * 60))
        assertTrue(overnight.inWindow(5 * 60))
        assertFalse(overnight.inWindow(6 * 60))
        assertFalse(tick(overnight).show)
        assertEquals(now + 11 * 3600000, tick(overnight).history.next)
        val late = now + (12 * 60 + 55) * 60000
        val h = tick(overnight, BubbleHistory(late), late).history
        assertEquals(late + 600000, h.next)
        assertTrue(tick(overnight, h, h.next).show)
        assertTrue(rule.copy(from = 60, until = 60).inWindow(720))
    }

    @Test
    fun narrowWindowAndQuietHours() {
        val r = rule.copy(from = 660, until = 665, frequency = BubbleFrequency.FIXED, every = 5)
        assertEquals(now + 86400000, tick(r).history.next)
        val prior = tick(r, BubbleHistory(), now - 3600000)
        assertEquals(now, prior.history.next)
        assertTrue(tick(r, prior.history).show)
        assertFalse(tick(r, BubbleHistory(now + 299000), now + 301000).show)
    }

    @Test
    fun longIntervalsPersistAndClockRollbackResetsOnlyOnce() {
        val fixed = rule.copy(from = 0, until = 0, frequency = BubbleFrequency.FIXED, every = 300)
        val h = tick(fixed).history
        assertEquals(h, tick(fixed, h, now + 1800000).history)
        val earlier = tick(fixed, h, now - 3600000)
        assertFalse(earlier.show)
        assertEquals(earlier.history, tick(fixed, earlier.history, now - 3599000).history)
    }

    @Test
    fun reducedMotionStaysStill() {
        assertTrue(BubbleDirection.entries.all { it.pick(true) == BubbleDirection.STILL })
        assertNotEquals(BubbleDirection.MIX, BubbleDirection.MIX.pick(false))
    }
}
