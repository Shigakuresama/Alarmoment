package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class AlarmRampTest {
    @Test
    fun allDurationsRiseSmoothlyFromTheRequestedStartToFullPlayerGain() {
        for (seconds in AlarmRamp.durations.drop(1)) for (start in AlarmRamp.starts) {
            val ramp = checkNotNull(AlarmRamp.from(seconds, start))
            assertEquals(seconds * 1000L, ramp.remainingMillis)
            assertEquals(start / 100f, ramp.gain(0f), .00001f)
            assertEquals(1f, ramp.gain(1f), .00001f)
            val gains = (0..100).map { ramp.gain(it / 100f) }
            assertTrue(gains.all { it in .01f..1f })
            assertTrue(gains.zipWithNext().all { (a, b) -> a < b && b - a < .021f })
        }
    }

    @Test
    fun aPauseDoesNotRestartTheQuietBeginning() {
        val first = checkNotNull(AlarmRamp.from(30, 1))
        val resumed = checkNotNull(AlarmRamp.from(30, 1, 15000L))
        assertEquals(15000L, resumed.remainingMillis)
        assertEquals(first.gain(.5f), resumed.gain(0f), .00001f)
        assertEquals(first.gain(.75f), resumed.gain(.5f), .00001f)
        assertNull(AlarmRamp.from(30, 1, 30000L))
        assertNull(AlarmRamp.from(30, 1, 60000L))
    }

    @Test
    fun aReplacementPlayerContinuesAtTheSamePointEvenAfterAPause() {
        val original = checkNotNull(AlarmRamp.from(30, 1))
        val resumed = checkNotNull(AlarmRamp.from(30, 1, 6000))
        val replacement = checkNotNull(resumed.after(3000))
        assertEquals(21000L, replacement.remainingMillis)
        assertEquals(original.gain(.30f), replacement.gain(0f), .00001f)
        assertEquals(original.gain(.65f), replacement.gain(.5f), .00001f)
        assertSame(replacement, replacement.after(-1))
        assertNull(replacement.after(21000))
        assertNull(replacement.after(Long.MAX_VALUE))
    }

    @Test
    fun disabledAndUnexpectedValuesCannotProduceAnIndefiniteOrSilentRamp() {
        assertNull(AlarmRamp.from(0, 1))
        assertNull(AlarmRamp.from(-1, 1))
        val ramp = checkNotNull(AlarmRamp.from(Int.MAX_VALUE, 0, -9))
        assertEquals(180000L, ramp.remainingMillis)
        assertEquals(.01f, ramp.gain(0f), .00001f)
        assertEquals(1f, ramp.gain(2f), .00001f)
    }
}
