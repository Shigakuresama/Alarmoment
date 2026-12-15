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
    private val due = BubbleHistory(now.localDay(zone), 0, now)

    private fun tick(
        r: BubbleRule = rule,
        old: BubbleHistory = due,
        at: Long = now,
        ok: Boolean = true,
    ) = BubblePolicy.evaluate(r, old, at, ok, zone, Random(4))

    @Test
    fun neverReplayMissedOrSuppressedCues() {
        assertFalse(tick(ok = false).show)
        assertFalse(tick(at = now + 6000).show)
        assertFalse(tick(r = rule.copy(enabled = false)).show)
        assertFalse(tick(r = rule.copy(text = " ")).show)
        assertTrue(tick().show)
    }

    @Test
    fun supportsOvernightAndAllDayWindows() {
        val overnight = rule.copy(from = 22 * 60, until = 6 * 60)
        assertTrue(overnight.inWindow(23 * 60))
        assertTrue(overnight.inWindow(5 * 60))
        assertFalse(overnight.inWindow(6 * 60))
        assertFalse(tick(overnight).show)
        assertTrue(rule.copy(from = 60, until = 60).inWindow(720))
    }

    @Test
    fun gapsAndDayCapSurviveReopening() {
        var h = due
        var clock = now
        for (i in 1..3) {
            val result = tick(old = h, at = clock)
            assertTrue(result.show)
            h = result.history
            assertEquals(i, h.count)
            if (i < 3) {
                assertTrue(h.next - clock in 1800000L..3600000L)
                clock = h.next
            }
        }
        assertFalse(tick(old = h.copy(next = clock + 3600000), at = clock + 3600000).show)
        assertEquals(0, tick(old = h, at = now + 86400000L).history.count)
    }

    @Test
    fun motionAndTimingAreBounded() {
        assertTrue(BubbleDirection.entries.all { it.pick(true) == BubbleDirection.STILL })
        val result = tick(rule.copy(from = 660, until = 665), BubbleHistory())
        assertTrue(result.history.next - now in 1000..300000)
        assertFalse(result.show)
        assertFalse(tick(old = due.copy(shown = now - 600000)).show)
    }
}
