package app.bridgealarm

import android.media.AudioManager
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.*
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
            assertEquals(10, engine.options.read().fadeSeconds)
            assertEquals(1, engine.options.read().fadeStartPercent)
            assertEquals(before, stream)
        } finally {
            engine.options.save(original)
        }
    }

    @Test
    fun onlyWarnForAnActiveAlarmWhenAndroidIsMuted() {
        check(
            shell("getprop ro.kernel.qemu").trim() == "1" &&
                shell("dumpsys account").contains("Accounts: 0") &&
                ui.activity.packageName == "app.bridgealarm.dev",
        )
        val before = stream
        check(before > 0 && engine.data.value.alarms.none { it.active })
        check(shell("settings get global zen_mode").trim() == "0")
        try {
            // API 36 enforces a nonzero minimum alarm slider. Total Silence actually mutes it.
            shell("cmd notification set_dnd none")
            waitFor { stream == 0 && shell("settings get global zen_mode").trim() == "2" }
            ui.activityRule.scenario.recreate()
            ready("Tools")
            ui.onNodeWithText("Total silence can mute alarms").assertDoesNotExist()
            engine.startSoundTest()
            waitFor { engine.data.value.alarms.any { it.soundTest && it.state == State.ARMED } }
            reveal(hasText("Total silence can mute alarms"))
            ui.onNodeWithText("Open Do Not Disturb").assertExists()
            shot("alarm-muted")
            assertEquals(0, stream)
        } finally {
            shell("cmd notification set_dnd off")
            engine.cancelSoundTest()
            waitFor { stream == before && engine.data.value.alarms.none { it.soundTest } }
        }
    }
}
