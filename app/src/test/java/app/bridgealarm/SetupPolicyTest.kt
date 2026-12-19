package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class SetupPolicyTest {
    private val ready =
        DeviceStatus(
            calendar = false,
            notifications = true,
            disabledChannel = false,
            exact = true,
            full = true,
            muted = false,
            automaticZone = true,
            zone = "UTC",
            background = BackgroundAccess(false, false, false),
        )

    @Test
    fun onlyAFreshLocalScheduleCanOpenTheWelcomePage() {
        val empty = ViewData(ready = true)
        val alarm = Alarm("first", "Morning", 300000L, Task.MATH)
        val source = Source("studio", Mode.TIMED, 0, Task.PHRASE)
        assertEquals(OpeningPage.LOADING, ViewData().openingPage())
        assertEquals(OpeningPage.READ_ERROR, ViewData(error = "Retry").openingPage())
        assertEquals(OpeningPage.WELCOME, empty.openingPage())
        assertEquals(OpeningPage.ALARMS, empty.copy(alarms = listOf(alarm)).openingPage())
        assertEquals(OpeningPage.ALARMS, empty.copy(sources = listOf(source)).openingPage())
    }

    @Test
    fun personalSetupVisitsOnlyUnmetAlarmPermissions() {
        for (flags in 0..31) {
            val status =
                ready.copy(
                    exact = flags and 1 != 0,
                    notifications = flags and 2 != 0,
                    full = flags and 4 != 0,
                    backup = flags and 8 != 0,
                    disabledChannel = flags and 16 != 0,
                )
            val expected = buildList {
                if (!status.exact) add(SetupStep.TIMING)
                if (!status.notifications || !status.backup || status.disabledChannel)
                    add(SetupStep.ALERTS)
                if (!status.full) add(SetupStep.LOCK_SCREEN)
            }
            assertEquals(expected, SetupStep.outstanding(status))
            // The optional over-apps page is explained once, after any missing access.
            val pages =
                generateSequence(SetupStep.WELCOME) { it.next(status) }
                    .drop(1)
                    .take(5)
                    .takeWhile { it != SetupStep.SOUND }
                    .toList()
            assertEquals(expected + SetupStep.OVER_APPS, pages)
            assertFalse(pages.contains(SetupStep.CALENDAR))
            assertEquals(SetupStep.SOUND, (pages.lastOrNull() ?: SetupStep.WELCOME).next(status))
        }
    }

    @Test
    fun screenAccessAndSchedulingAreIndependentOnEveryPermissionCombination() {
        for (flags in 0..31) {
            val device =
                ready.copy(
                    notifications = flags and 1 != 0,
                    disabledChannel = flags and 2 != 0,
                    full = flags and 4 != 0,
                    exact = flags and 8 != 0,
                    backup = flags and 16 != 0,
                )
            // The backup sound may need attention, but it cannot prevent a visible alarm.
            val steps = SetupStep.outstanding(device.copy(backup = true))
            val screen = steps.firstOrNull { it != SetupStep.TIMING }
            assertEquals(screen, device.screenStep)
            assertEquals(screen == null, device.canShowAlarmScreen)
            assertEquals(steps.firstOrNull(), device.groupAlarmStep)
        }
    }

    @Test
    fun returningFromSettingsReadsTheNewStatusWithoutInventingOtherGrants() {
        val denied = ready.copy(exact = false, full = false)
        assertEquals(SetupStep.TIMING, SetupStep.WELCOME.next(denied))
        val granted = denied.copy(exact = true)
        assertEquals(SetupStep.LOCK_SCREEN, SetupStep.TIMING.next(granted))
        assertEquals(SetupStep.OVER_APPS, SetupStep.WELCOME.next(ready))
        assertEquals(SetupStep.OVER_APPS, SetupStep.WELCOME.next(ready.copy(calendar = true)))
        assertEquals(SetupStep.SOUND, SetupStep.OVER_APPS.next(ready))
        assertFalse(SetupStep.CALENDAR.ready(ready))
    }
}
