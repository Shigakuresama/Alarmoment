package app.bridgealarm

import android.media.AudioManager
import android.os.ParcelFileDescriptor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class AlarmVolumeTest : ToolFlow() {
    private val audio
        get() = ui.activity.getSystemService(AudioManager::class.java)

    private val stream
        get() = audio.getStreamVolume(AudioManager.STREAM_ALARM)

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(
                InstrumentationRegistry.getInstrumentation()
                    .uiAutomation
                    .executeShellCommand(command),
            )
            .bufferedReader()
            .use { it.readText() }

    @Test
    fun chooseASoftStartAndKeepTheAndroidAlarmLevel() {
        val before = stream
        val original = engine.options.read()
        try {
            tab("Settings")
            reveal(hasText("Sound & snooze"))
            tap("Sound & snooze")
            ready("Gradual volume")
            skipGuide()
            choose("10 s")
            ready("1%")
            choose("5%")
            ready("5% to 100% in 10 s")
            choose("1%")
            ready("1% to 100% in 10 s")
            ui.activityRule.scenario.recreate()
            ready("Gradual volume")
            ready("1% to 100% in 10 s")
            reveal(hasText("Adjust alarm volume"))
            shot("gradual-volume")
            val label = "Pause sound during challenges"
            val pause = hasText(label) and isToggleable()
            reveal(pause)
            ui.onNode(pause)
                .assertHeightIsAtLeast(48.dp)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            // Hit the actual label rather than invoking the row's accessibility action.
            ui.onNodeWithText(label, useUnmergedTree = true).performTouchInput { click() }
            ui.waitForIdle()
            assertEquals(!original.quiet, engine.options.read().quiet)
            ui.onNode(pause).performScrollTo().performClick()
            ui.waitForIdle()
            assertEquals(original.quiet, engine.options.read().quiet)
            if (original.quiet)
                reveal(hasText("Sound pauses when you start answering", substring = true))
            shot("challenge-pause")
            assertEquals(10, engine.options.read().fadeSeconds)
            assertEquals(1, engine.options.read().fadeStartPercent)
            assertEquals(before, stream)
        } finally {
            engine.options.save(original)
        }
    }

    private fun requireCleanEmulator() {
        check(
            shell("getprop ro.kernel.qemu").trim() == "1" &&
                shell("dumpsys account").contains("Accounts: 0") &&
                ui.activity.packageName == "app.bridgealarm.dev",
        )
        check(shell("settings get global zen_mode").trim() == "0")
    }

    @Test
    fun theVisibleSliderTracksAndroidWithoutReopeningSettings() {
        requireCleanEmulator()
        val before = stream
        val maximum = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        val changed = if (before > 1) before - 1 else 2
        check(before > 0 && changed <= maximum)
        val activity = ui.activity
        fun readout(value: Int) = "Android alarm volume · $value of $maximum"
        fun set(value: Int) {
            audio.setStreamVolume(AudioManager.STREAM_ALARM, value, 0)
            waitFor { stream == value }
        }
        tab("Settings")
        reveal(hasText("Sound & snooze"))
        tap("Sound & snooze")
        ready("Gradual volume")
        skipGuide()
        ready(readout(before))
        try {
            set(changed)
            ready(readout(changed), 4000)
            assertSame(activity, ui.activity)
        } finally {
            set(before)
        }
        ready(readout(before), 4000)
        assertSame(activity, ui.activity)
    }

    @Test
    fun onlyWarnForAnActiveAlarmWhenAndroidIsMuted() {
        requireCleanEmulator()
        val before = stream
        check(before > 0 && engine.data.value.alarms.none { it.active })
        val activity = ui.activity
        try {
            // API 36 enforces a nonzero minimum alarm slider. Total Silence actually mutes it.
            shell("cmd notification set_dnd none")
            waitFor { stream == 0 && shell("settings get global zen_mode").trim() == "2" }
            waitFor { activity.alarmLevel.level.muted }
            ui.onNodeWithText("Total silence can mute alarms").assertDoesNotExist()
            // Nothing here needs it to ring, so it waits longer than the slowest phone takes.
            engine.startSoundTest(SOUND_TEST_DEEP_MS)
            waitFor { engine.data.value.alarms.any { it.soundTest && it.state == State.ARMED } }
            // Android also reports a volume of zero, so one banner covers both.
            reveal(hasText("2 sound settings need attention"))
            ui.onNodeWithText("Total silence can mute alarms").assertDoesNotExist()
            shot("alarm-muted")
            tap("Check sound")
            ready("Total silence can mute alarms")
            ui.onNodeWithText("Open Do Not Disturb").assertExists()
            ui.onNodeWithText("Alarm volume is off").assertExists()
            shot("sound-checklist")
            assertEquals(0, stream)
            shell("cmd notification set_dnd off")
            waitFor { !activity.alarmLevel.level.muted }
            waitFor {
                ui.onAllNodesWithText("Total silence can mute alarms")
                    .fetchSemanticsNodes()
                    .isEmpty()
            }
            ready("No sound problems found")
            ui.onNodeWithText("sound settings need attention", substring = true).assertDoesNotExist()
            assertSame(activity, ui.activity)
            assertTrue(engine.data.value.alarms.any { it.soundTest && it.state == State.ARMED })
        } finally {
            shell("cmd notification set_dnd off")
            endSoundTest()
            waitFor { stream == before }
        }
    }
}
