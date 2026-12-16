package app.bridgealarm

import android.os.PowerManager
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

/** A fake player lets the service and the first edit arrive in either order. */
class AudioSessionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val power = instrumentation.targetContext.getSystemService(PowerManager::class.java)
    private val session = AudioSession()
    private val player = RecordingPlayer()

    private class RecordingPlayer : AlarmAudio {
        val starts = mutableListOf<Long>()
        var stops = 0

        override fun ring(elapsedMillis: Long) {
            starts.add(elapsedMillis)
        }

        override fun stop() {
            stops++
        }
    }

    @org.junit.After fun release() = instrumentation.runOnMainSync { session.detach() }

    @Test
    fun firstEditCanBeatServiceStartup() = instrumentation.runOnMainSync {
        session.interact("first")
        session.attach(player, power, "first")
        session.attach(player, power, "first")
        assertTrue(session.pausedFor("first"))
        assertFalse(session.holdingCompletionLock)
        assertTrue(player.starts.isEmpty())
        session.leftChallenge()
        assertEquals(1, player.starts.size)
        session.interact("first")
        val stops = player.stops
        session.interact("first")
        assertEquals(stops, player.stops)
        session.detach()
        assertNull(session.pause.value)
        session.attach(player, power, "first")
        assertEquals(2, player.starts.size)
        session.solved("first")
        assertTrue(session.holdingCompletionLock)
        session.detach()
        assertFalse(session.holdingCompletionLock)
    }

    @Test
    fun onlyTheActiveAlarmCanPauseOrResume() = instrumentation.runOnMainSync {
        session.attach(player, power, "first")
        session.interact("first")
        session.solved("first")
        session.leftChallenge()
        assertTrue(session.holdingCompletionLock)
        assertEquals(1, player.starts.size)
        session.advance("second")
        assertFalse(session.holdingCompletionLock)
        session.solved("first")
        session.interact("first")
        assertNull(session.pause.value)
        assertEquals(listOf(0L, 0L), player.starts)
        session.interact("second")
        assertTrue(session.pausedFor("second"))
        session.leftChallenge()
        session.leftChallenge()
        assertEquals(3, player.starts.size)
    }

    @Test
    fun pendingSaveHasItsOwnShortGuard() {
        instrumentation.runOnMainSync {
            session.solved("first")
            assertFalse(session.holdingCompletionLock)
            session.attach(player, power, "first")
            assertTrue("Late attachment must protect a pending save", session.holdingCompletionLock)
            session.attach(RecordingPlayer(), power, "first")
            session.attach(player, power, "first")
            session.leftChallenge()
            assertTrue(session.pausedFor("first"))
            assertTrue(player.starts.isEmpty())
        }
        waitFor(9000) { !session.pausedFor("first") }
        instrumentation.runOnMainSync {
            assertFalse(session.holdingCompletionLock)
            assertEquals(1, player.starts.size)
        }
    }
}
