package app.bridgealarm

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class OpeningTipsTest : ToolFlow() {
    private fun launch(history: Boolean = false) {
        val here = ui.activity
        val intent =
            Intent(Intent.ACTION_MAIN)
                .setClass(here, MainActivity::class.java)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (history) intent.addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        ui.runOnUiThread { here.startActivity(intent) }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        ui.waitForIdle()
    }

    @Test
    fun spacedTipsSurviveRotationAndCanBeTurnedOff() {
        skipGuide()
        val id = "studio-test-tips"
        val db = Store.open(ui.activity.createDeviceProtectedStorageContext())
        val original = ui.activity.tips.read()
        val enabled = ui.activity.tips.enabled
        val fixture =
            Alarm(
                id,
                "Morning run",
                System.currentTimeMillis() + 7_200_000L,
                Task.MATH,
                clock = "08:00",
            )
        val readyForTip = TipCadence(visits = 3)
        try {
            check(engine.data.value.alarms.none { it.id == id || it.soundTest })
            db.records().put(fixture)
            engine.refresh()
            waitFor { engine.data.value.alarms.any { it.id == id && it.state == State.ARMED } }
            reveal(hasText("Morning run", substring = true))
            assertTrue(engine.prefs.getBoolean(Destination.ALARMS.lesson().key, false))
            ui.activity.tips.enable(true)
            ui.activity.tips.save(readyForTip)
            launch(history = true)
            ui.onNodeWithText("Quick tip").assertDoesNotExist()
            assertEquals(readyForTip, ui.activity.tips.read())
            launch()
            ready("Try a challenge tonight")
            val shown = ui.activity.tips.read()
            assertTrue(shown.lastShown > 0)
            shot("opening-tip")
            ui.activityRule.scenario.recreate()
            ready("Try a challenge tonight")
            assertEquals(shown, ui.activity.tips.read())
            choose("Challenge library")
            skipGuide()
            reveal(hasText("Silent practice"))
            tab("Alarms")
            reveal(hasText("Morning run", substring = true))
            launch()
            ui.onNodeWithText("Quick tip").assertDoesNotExist()
            assertEquals(shown, ui.activity.tips.read())
            ui.activity.tips.save(readyForTip.copy(next = 1))
            launch()
            ready("Wake up gently")
            choose("Not now")
            ui.onNodeWithText("Quick tip").assertDoesNotExist()
            assertTrue(ui.activity.tips.enabled)
            ui.activity.tips.save(readyForTip.copy(next = 3))
            launch()
            ready("Say it in one line")
            engine.startSoundTest()
            waitFor { engine.data.value.alarms.any { it.soundTest && it.state == State.ARMED } }
            waitFor { ui.onAllNodesWithText("Quick tip").fetchSemanticsNodes().isEmpty() }
            engine.cancelSoundTest()
            waitFor { engine.data.value.alarms.none { it.soundTest } }
            ui.onNodeWithText("Quick tip").assertDoesNotExist()
            ui.activity.tips.save(readyForTip.copy(next = 2))
            launch()
            ready("A quiet reminder")
            choose("Turn off tips")
            ui.activityRule.scenario.recreate()
            reveal(hasText("Morning run", substring = true))
            assertFalse(ui.activity.tips.enabled)
            ui.activity.tips.save(readyForTip)
            launch()
            ui.onNodeWithText("Quick tip").assertDoesNotExist()
            assertEquals(readyForTip, ui.activity.tips.read())
            tab("Settings")
            ready("Alarm setup")
            skipGuide()
            val toggle = hasText("Occasional tips") and isToggleable()
            reveal(toggle)
            ui.onNode(toggle).assertIsOff().performClick().assertIsOn()
            assertTrue(ui.activity.tips.enabled)
            val alarm = engine.data.value.alarms.single { it.id == id }
            assertEquals(fixture.fire, alarm.fire)
            assertEquals(State.ARMED, alarm.state)
        } finally {
            engine.cancelSoundTest()
            ui.activity.tips.enable(enabled)
            ui.activity.tips.save(original)
            engine.modify(id, true)
            waitFor { engine.data.value.alarms.none { it.id == id } }
            db.close()
        }
    }
}
