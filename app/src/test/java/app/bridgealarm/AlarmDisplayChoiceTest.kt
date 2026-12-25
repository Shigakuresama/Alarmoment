package app.bridgealarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Updating must never change whether alarms open over other apps. */
class AlarmDisplayChoiceTest {
    // Installs older than 0.5.10 never stored the version that settled the choice.
    private val beforeSettling = 0

    private fun settle(
        stored: Boolean? = null,
        updated: Boolean = true,
        setupDone: Boolean = true,
        granted: Boolean = true,
        bubblesOutside: Boolean = false,
        priorVersionCode: Int = beforeSettling,
    ) = AlarmDisplay.settle(stored, updated, setupDone, granted, bubblesOutside, priorVersionCode)

    @Test
    fun aFreshInstallStaysUndecidedUntilChosen() {
        assertNull(settle(updated = false))
        assertNull(settle(updated = false, setupDone = false))
    }

    @Test
    fun anUpdateFrom056WithAccessAndNoBubblesKeepsItOn() {
        assertEquals(true, settle())
    }

    @Test
    fun anUpdateFrom056WithoutAccessStaysUndecided() {
        assertNull(settle(granted = false))
    }

    @Test
    fun anUpdateBeforeSetupWasFinishedStaysUndecided() {
        assertNull(settle(setupDone = false))
    }

    /**
     * 0.5.8 and 0.5.9 can grant Display over other apps from the Bubble reminders screen without
     * storing an alarm choice. Bubbles on the phone screen must never turn alarms over apps on.
     */
    @Test
    fun anUpdateFrom058Or059WithAccessGrantedForBubblesStaysUndecided() {
        assertNull(settle(bubblesOutside = true))
        assertNull(settle(bubblesOutside = true, setupDone = false))
    }

    /** Continue on the setup page, or turning bubbles on there, stored off in 0.5.7 to 0.5.9. */
    @Test
    fun anUpdateFrom058Or059WithAnExplicitOffKeepsItOff() {
        assertEquals(false, settle(stored = false))
        assertEquals(false, settle(stored = false, bubblesOutside = true))
    }

    @Test
    fun aStoredOnAlwaysWins() {
        assertEquals(true, settle(stored = true, updated = false, granted = false))
        assertEquals(true, settle(stored = true, bubblesOutside = true, priorVersionCode = 21))
    }

    @Test
    fun anUpdateFrom0510OrLaterNeverTurnsItOn() {
        assertNull(settle(priorVersionCode = 21))
        assertNull(settle(priorVersionCode = 2103))
    }
}
