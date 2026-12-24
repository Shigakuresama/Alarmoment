package app.bridgealarm

import android.Manifest
import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

/** Requires a disposable emulator with alarm access denied and a blank profile. */
class SetupJourneyTest : PhoneFlow() {
    @Test
    fun skippingDoesNotRequestAnythingAndSetupCanBeReopened() {
        ready("Set up alarms")
        ui.onNodeWithText("Alarms").assertDoesNotExist()
        assertFalse(ui.activity.exact())
        assertFalse(ui.activity.full())
        assertFalse(ui.activity.has(Manifest.permission.POST_NOTIFICATIONS))
        for (feature in
            listOf(
                "Alarms that follow your plans",
                "Stay ahead of your calendar",
                "Wake up with a challenge",
                "Try a quieter reminder",
            )) {
            ui.onNodeWithText(feature).assertExists()
        }
        ui.onNodeWithText("Skip for now").assertIsDisplayed()
        ui.onNodeWithText("Privacy policy").assertIsDisplayed()
        shot("welcome")
        choose("Set up alarms")
        ready("Ring on time")
        ui.activityRule.scenario.recreate()
        ready("Ring on time")
        shot("timing")
        choose("Skip this step")
        ready("See your alerts")
        shot("notifications")
        choose("Skip this step")
        ready("Wake the screen")
        shot("lock-screen")
        ui.onNodeWithContentDescription("Back").performClick()
        ready("See your alerts")
        choose("Skip this step")
        ready("Wake the screen")
        choose("Skip this step")
        // Both over-apps choices are explained and stay off until turned on.
        ready("Over your other apps")
        ui.onNodeWithText("Alarms open over apps").assertIsOff()
        ui.onNode(hasText("Bubble reminders on screen")).let {
            if (android.os.Build.VERSION.SDK_INT >= 30) it.assertIsOff() else it.assertDoesNotExist()
        }
        shot("over-apps")
        choose("Continue")
        ready("Review skipped steps")
        ui.onNodeWithText("Test in 2 minutes").assertDoesNotExist()
        ui.onNodeWithText("Test in 15 seconds").assertDoesNotExist()
        ui.onNodeWithText("Allow calendar access").assertDoesNotExist()
        choose("Review skipped steps")
        ready("Ring on time")
        ui.onNodeWithContentDescription("Exit setup").performClick()
        ready("Set a personal alarm")
        tab("Calendars")
        ready("Allow calendar access")
        tab("Groups")
        ready("How to connect")
        tab("Alarms")
        ready("Set a personal alarm")
        ui.activityRule.scenario.recreate()
        ready("Set a personal alarm")
        for (text in
            listOf(
                "Set up alarms",
                "Allow notifications",
                "Test in 2 minutes",
                "Test in 15 seconds",
                "Allow calendar access",
            )) ui.onNodeWithText(text).assertDoesNotExist()
        assertFalse(engine.prefs.contains("requested:" + Manifest.permission.POST_NOTIFICATIONS))
        assertFalse(engine.prefs.contains("requested:" + Manifest.permission.READ_CALENDAR))
        assertTrue(engine.data.value.alarms.isEmpty())
        shot("clean-home")
        tab("Settings")
        ready("Alarm setup")
        choose("Alarm setup")
        choose("Run setup guide")
        ready("Set up alarms")
        ui.onNodeWithText("Wake up with a challenge").assertExists()
        choose("Set up alarms")
        ready("Ring on time")
        ui.onNodeWithContentDescription("Back").performClick()
        choose("Skip for now")
        ready("Run setup guide")
        ui.onNodeWithContentDescription("Back to settings").performClick()
        ready("Challenge library")
    }

    @Test
    fun upgradeWithHistoryDoesNotCoverExistingAlarms() {
        if (engine.data.value.alarms.isEmpty()) connectStudio()
        engine.prefs.edit().remove(SETUP_DONE).apply()
        ui.activityRule.scenario.close()
        val scenario = androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java)
        try {
            ready("Scheduled on this phone")
            ui.onNodeWithText("Set up alarms").assertDoesNotExist()
        } finally {
            scenario.close()
        }
    }
}
