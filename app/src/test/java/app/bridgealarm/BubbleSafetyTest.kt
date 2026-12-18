package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class BubbleSafetyTest {
    @Test
    fun displayRequiresEveryCheck() {
        val normal = BubbleScreen(true, true, false, false, true, false)
        assertTrue(normal.safe)
        listOf(
                normal.copy(interactive = false),
                normal.copy(unlocked = false),
                normal.copy(inCall = true),
                normal.copy(ringing = true),
                normal.copy(barsVisible = false),
                normal.copy(typing = true),
            )
            .forEach { assertFalse(it.safe) }
    }

    @Test
    fun fullScreenPausesUnlessThePersonAllowsIt() {
        val fullScreen = BubbleScreen(true, true, false, false, barsVisible = false, typing = false)
        assertFalse(fullScreen.safe)
        assertTrue(fullScreen.copy(pauseFullScreen = false).safe)
        // Allowing full screen never overrides the other protections.
        assertFalse(fullScreen.copy(pauseFullScreen = false, typing = true).safe)
        assertFalse(fullScreen.copy(pauseFullScreen = false, inCall = true).safe)
        assertFalse(fullScreen.copy(pauseFullScreen = false, unlocked = false).safe)
    }
}
