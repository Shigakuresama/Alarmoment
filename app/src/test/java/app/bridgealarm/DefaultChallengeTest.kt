package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class DefaultChallengeTest {
    @Test
    fun dismissIsTheDefaultUntilAnotherChallengeIsStarred() {
        assertEquals(Task.SIMPLE, defaultTask(null))
        assertEquals(Task.SIMPLE, defaultTask("NOT_A_CHALLENGE"))
        for (task in Task.entries) assertEquals(task, defaultTask(task.name))
    }

    @Test
    fun everyListOffersDismissFirstAndEachChallengeOnce() {
        assertEquals(Task.SIMPLE, challengeOrder.first())
        assertEquals(Task.entries.toSet(), challengeOrder.toSet())
        assertEquals(Task.entries.size, challengeOrder.size)
    }

    @Test
    fun strictRingingSwapsDismissForAPhraseAndGivesItBack() {
        val on = StrictSwap(Task.SIMPLE).turn(true)
        assertEquals(Task.PHRASE, on.task)
        assertTrue(on.swapped)
        assertEquals(StrictSwap(Task.SIMPLE), on.turn(false))
        // A challenge picked by hand is never replaced, before or after.
        assertEquals(StrictSwap(Task.MATH), StrictSwap(Task.MATH).turn(true))
        assertEquals(StrictSwap(Task.PHRASE), StrictSwap(Task.PHRASE).turn(false))
    }
}
