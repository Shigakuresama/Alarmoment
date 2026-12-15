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
    fun skipGamesUnknownAndRestrictedContexts() {
        assertTrue(allowBubbleOverApp(false, true, false))
        assertFalse(allowBubbleOverApp(true, true, false))
        assertFalse(allowBubbleOverApp(false, false, false))
        assertFalse(allowBubbleOverApp(false, true, true))
    }
}
