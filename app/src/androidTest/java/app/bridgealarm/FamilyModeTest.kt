package app.bridgealarm

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.junit.Assert.*
import org.junit.Test

class FamilyModeTest : PhoneFlow() {
    private val service
        get() = ui.activity.groups()

    private fun birth(year: String) {
        fill("Month", "4")
        fill("Day", "2")
        fill("Year", year)
        choose("Continue")
    }

    private fun neutralScreen() {
        ready("When were you born?")
        ui.onNodeWithText("Quick guide", substring = true).assertDoesNotExist()
        ui.onNodeWithText("adult", substring = true, ignoreCase = true).assertDoesNotExist()
        ui.onNodeWithText("Continue with Google").assertDoesNotExist()
        ui.onNodeWithText("Use personal alarms").assertExists()
        ui.onNodeWithText("Privacy policy").assertExists()
        assertFalse(service.access.allowed)
    }

    // Exercise the same form in offline CI without connecting to the live service.
    private fun screen() {
        val a = ui.activity
        ui.runOnUiThread {
            a.setContent {
                BridgeTheme {
                    val mode by a.groups().access.mode.collectAsStateWithLifecycle()
                    Surface(
                        Modifier.fillMaxSize().safeDrawingPadding(),
                        color = colors.background,
                    ) {
                        FamilyMode(a, mode) {}
                    }
                }
            }
        }
    }

    @Test
    fun refusesNetworkBeforeAChoiceAndKeepsPersonalModeAcrossRestart() {
        assertEquals(SharingMode.ASK, service.access.mode.value)
        screen()
        neutralScreen()
        shot("age-check")
        choose("Continue")
        ready("Enter a valid date with a four-digit year.")
        birth("1992")
        ready("Before you connect")
        assertFalse(service.access.allowed)
        shot("age-safety")
        ui.activityRule.scenario.recreate()
        screen()
        ready("When were you born?")
        ui.onNodeWithText("1992").assertDoesNotExist()
        birth((java.time.LocalDate.now().year - 11).toString())
        ready("Personal alarms only")
        ui.onNodeWithText("Quick guide", substring = true).assertDoesNotExist()
        shot("age-personal")
        assertEquals(SharingMode.PERSONAL, SharingAccess(ui.activity).mode.value)
        assertFalse(service.access.choose(true))
        val result = runCatching {
            service.checkConnection("https://example.invalid")
        }
            .exceptionOrNull()
        assertEquals("personal", (result as? RemoteError)?.kind)
        ui.activityRule.scenario.recreate()
        screen()
        ready("Personal alarms only")
        ui.onNodeWithText("When were you born?").assertDoesNotExist()
        ui.onNodeWithText("Username").assertDoesNotExist()
        ui.onNodeWithText("Continue with Google").assertDoesNotExist()
    }

    @Test
    fun skippedAndUnderageUsersGetPersonalAlarmsOnAConnectedBuild() {
        assertTrue(pinned(BuildConfig.SHARING_ORIGIN))
        ready("Skip for now")
        tap("Privacy policy")
        ready("Close")
        tap("Close")
        choose("Skip for now")
        ready("Set a personal alarm")
        tab("Settings")
        ready("Alarm setup")
        choose("About & privacy")
        ready("Developer")
        choose("Privacy policy")
        ready("Close")
        tap("Close")
        tab("Groups")
        neutralScreen()
        shot("neutral-live")
        choose("Use personal alarms")
        ready("Set a personal alarm")
        assertFalse(service.access.allowed)
        tab("Settings")
        ready("Alarm setup")
        choose("Cloud backup")
        neutralScreen()
        choose("Use personal alarms")
        ready("Set a personal alarm")
        tab("Groups")
        neutralScreen()
        birth((java.time.LocalDate.now().year - 16).toString())
        ready("Personal alarms only")
        ui.activityRule.scenario.recreate()
        ready("Personal alarms only")
        assertEquals(SharingMode.PERSONAL, service.access.mode.value)
        assertNull(service.state.value.view)
        ui.onNodeWithText("Username").assertDoesNotExist()
        ui.onNodeWithText("Continue with Google").assertDoesNotExist()
        choose("Go to alarms")
        ready("Set a personal alarm")
        tab("Settings")
        ready("Alarm setup")
        choose("Cloud backup")
        ready("Personal alarms only")
        ui.onNodeWithText("When were you born?").assertDoesNotExist()
        ui.onNodeWithText("Save encrypted file").assertDoesNotExist()
        ui.onNodeWithText("Continue with Google").assertDoesNotExist()
        ui.onNodeWithText("Quick guide", substring = true).assertDoesNotExist()
        choose("Go to alarms")
        ready("Set a personal alarm")
        choose("Set a personal alarm")
        ready("Personal alarm")
        tap("Cancel")
        tab("Settings")
        choose("Family controls")
        ready("Verify screen lock")
        tap("Cancel")
        tab("Groups")
        ready("Personal alarms only")
        shot("personal-live")
    }

    @Test
    fun familySwitchRequiresThePhoneOwnerToReopenTheGate() {
        assertTrue(pinned(BuildConfig.SHARING_ORIGIN))
        ready("Skip for now")
        choose("Skip for now")
        tab("Settings")
        choose("Family controls")
        tap("Turn off Groups")
        waitFor { service.access.mode.value == SharingMode.OFF }
        tab("Groups")
        ready("Personal alarms only")
        assertFalse(service.access.choose(true))
        tab("Settings")
        choose("Family controls")
        tap("Verify screen lock")
        ready("Set a screen lock in Android settings first.")
        assertEquals(SharingMode.OFF, SharingAccess(ui.activity).mode.value)
        shot("family-switch")
    }
}
