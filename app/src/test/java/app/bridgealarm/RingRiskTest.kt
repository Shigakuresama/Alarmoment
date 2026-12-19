package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class RingRiskTest {
    private val healthy =
        DeviceStatus(
            calendar = false,
            notifications = true,
            disabledChannel = false,
            exact = true,
            full = true,
            muted = false,
            automaticZone = true,
            zone = "UTC",
            background = BackgroundAccess(saver = false, restricted = false, exempt = false),
        )

    @Test
    fun aHealthyPhoneShowsNoBanner() {
        assertNull(healthy.ringRisk(linked = false))
        assertNull(healthy.ringRisk(linked = true))
    }

    @Test
    fun problemsWithTheirOwnPromptsAreLeftToThem() {
        // Exact access, Do Not Disturb, volume and over-apps are already explained on Home.
        val covered =
            healthy.copy(
                exact = false,
                muted = true,
                totalSilence = true,
                overAppsWanted = true,
                backup = false,
            )
        assertNull(covered.ringRisk(linked = true))
    }

    @Test
    fun alertsComeBeforeTheLockScreenAndBattery() {
        val everything =
            healthy.copy(
                notifications = false,
                full = false,
                background = healthy.background.copy(restricted = true),
            )
        assertEquals(RingRisk.ALERTS, everything.ringRisk(linked = false))
        assertEquals(RingRisk.ALERTS, healthy.copy(disabledChannel = true).ringRisk(false))
        assertEquals(
            RingRisk.LOCK_SCREEN,
            everything.copy(notifications = true).ringRisk(linked = false),
        )
        assertEquals(
            RingRisk.BACKGROUND,
            everything.copy(notifications = true, full = true).ringRisk(linked = false),
        )
    }

    @Test
    fun batterySaverOnlyMattersForLinkedCalendars() {
        val saver = healthy.copy(background = healthy.background.copy(saver = true))
        assertNull(saver.ringRisk(linked = false))
        assertEquals(RingRisk.BACKGROUND, saver.ringRisk(linked = true))
    }
}
