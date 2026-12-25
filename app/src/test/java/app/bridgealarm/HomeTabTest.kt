package app.bridgealarm

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeTabTest {
    @Test
    fun aPageStaysUnderTheTabItWasOpenedFrom() {
        for (tab in Destination.tabs) assertEquals(tab, homeTab(tab, emptyList()))
        val alarms = listOf(Destination.ALARMS)
        assertEquals(Destination.ALARMS, homeTab(Destination.ASSISTANT, alarms))
        assertEquals(
            Destination.ALARMS,
            homeTab(Destination.SOUNDS, alarms + Destination.ASSISTANT),
        )
        assertEquals(
            Destination.SETTINGS,
            homeTab(Destination.ASSISTANT, listOf(Destination.SETTINGS)),
        )
        // Opened by itself, for example after Android closed the app.
        assertEquals(Destination.SETTINGS, homeTab(Destination.ASSISTANT, emptyList()))
    }
}
