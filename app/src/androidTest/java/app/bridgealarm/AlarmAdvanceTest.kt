package app.bridgealarm

import android.app.AlarmManager
import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

class AlarmAdvanceTest : ToolFlow() {
    @Test
    fun theEditorAndAndroidAgreeOnHoursMinutesAndSeconds() {
        val label = "Morning train"
        val manager = ui.activity.getSystemService(AlarmManager::class.java)
        fun current() = engine.data.value.alarms.singleOrNull { it.title == label }
        check(engine.data.value.alarms.none { it.active })
        val now = System.currentTimeMillis()
        // Avoid the upcoming minute on a phone whose clock is already close to the test alarm.
        val hours =
            if (manualTiming(null, "07:00", 127, now, leadSeconds = 3930).at - now < 180000) 2
            else 1
        val advance = hours * 3600 + 330
        try {
            skipGuide()
            ui.onNodeWithContentDescription("Add alarm").performClick()
            ready("Manual alarm")
            choose("Daily")
            fill("Label", label)
            choose("Ring early")
            ready("Apply")
            fun set(name: String, value: String) =
                ui.onNodeWithContentDescription(name)
                    .performScrollTo()
                    .performTextReplacement(value)
            set("Hours", hours.toString())
            set("Minutes", "05")
            set("Seconds", "60")
            ui.onNodeWithText("Apply").assertIsNotEnabled()
            set("Seconds", "30")
            ready(earlyLabel(advance))
            ui.activityRule.scenario.recreate()
            ready("Apply")
            ready(earlyLabel(advance))
            shot("advance-picker")
            tap("Apply")
            ready(earlyLabel(advance))
            val alert = manualTiming(null, "07:00", 127, now, leadSeconds = advance).at
            ui.onNodeWithText(ui.activity.time(alert), substring = true).performScrollTo()
            shot("advance-editor")
            val save = hasText("Save") and isEnabled()
            waitFor { ui.onAllNodes(save).fetchSemanticsNodes().size == 1 }
            ui.onNode(save).performClick()
            waitFor { current()?.state == State.ARMED }
            val row = checkNotNull(current())
            assertEquals(advance, row.leadSeconds)
            assertEquals(alert, row.fire)
            assertEquals(advance * 1000L, row.start - row.fire)
            assertEquals(row.fire, manager.nextAlarmClock?.triggerTime)
            ready(ui.activity.time(row.fire))
            shot("advance-home")
            reveal(hasText("Skip next"))
            tap("Skip next")
            ready("Undo skip")
            val later = checkNotNull(current())
            assertTrue(later.fire > row.fire)
            assertEquals(row.start.localDay(), later.skippedDay)
            assertEquals(advance * 1000L, later.start - later.fire)
            choose("Undo skip")
            ready("Skip next")
            assertEquals(alert, current()?.fire)
            choose("Edit")
            ready(earlyLabel(advance))
            choose("Ring early")
            tap("Reset to zero")
            tap("Apply")
            ready("On time")
            tap("Cancel")
            assertEquals(advance, current()?.leadSeconds)
            assertEquals(alert, manager.nextAlarmClock?.triggerTime)
        } finally {
            current()?.let { engine.modify(it.id, true) }
            waitFor { current() == null }
        }
    }
}
