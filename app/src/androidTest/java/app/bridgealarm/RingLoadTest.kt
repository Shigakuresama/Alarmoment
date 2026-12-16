package app.bridgealarm

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*
import org.junit.Assert.*

class RingLoadTest {
    @get:Rule val ui = createComposeRule()

    @Test
    fun aReadFailureOffersRetryAndCloseWithoutDismissingAnAlarm() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("isolated") == "yes")
        val failure = ViewData(error = "unavailable")
        val loading = ViewData()
        val ringing = Alarm("qa", "Sample", 1, Task.CODE, state = State.RINGING)
        assertFalse(loading.ringWindowMayClose)
        assertTrue(failure.ringWindowMayClose)
        assertTrue(ViewData(ready = true).ringWindowMayClose)
        for (view in listOf(loading, failure, ViewData(ready = true))) {
            assertFalse(view.copy(alarms = listOf(ringing)).ringWindowMayClose)
        }
        val view = mutableStateOf(loading)
        var closes = 0
        ui.setContent {
            BridgeTheme {
                RingStartup(
                    failed = view.value.error.isNotBlank(),
                    retry = { view.value = loading },
                    close = { closes++ },
                )
            }
        }
        ui.onNodeWithText("Opening alarm…").assertIsDisplayed()
        ui.onNodeWithText("Close").assertDoesNotExist()
        ui.runOnIdle { view.value = failure }
        ui.onNodeWithText("Try again").assertIsDisplayed()
        ui.onNodeWithText("unavailable").assertDoesNotExist()
        captureScreen("ring-retry")
        ui.onNodeWithText("Try again").performClick()
        ui.onNodeWithText("Opening alarm…").assertIsDisplayed()
        ui.onNodeWithText("Close").assertDoesNotExist()
        assertEquals(0, closes)
        ui.runOnIdle { view.value = failure }
        ui.onNodeWithText("Close").performClick()
        ui.runOnIdle { assertEquals(1, closes) }
    }
}
