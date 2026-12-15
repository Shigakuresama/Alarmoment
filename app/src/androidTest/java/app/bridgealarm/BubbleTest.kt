package app.bridgealarm

import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

class BubbleTest : PhoneFlow() {
    @Test
    fun dueOnlyWhenInUse() {
        val store = ui.activity.bubbles
        val previous = store.rule.value
        val old = store.history
        val allDay =
            BubbleRule(
                text = "Time for a break",
                from = 0,
                until = 0,
                enabled = true,
                direction = BubbleDirection.STILL,
            )
        val scenario = ui.activityRule.scenario
        try {
            ui.runOnIdle { store.update(allDay) }
            ui.waitUntil(10000) { store.history.next > 0 }
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            val day = java.time.LocalDate.now().toEpochDay()
            val now = System.currentTimeMillis()
            store.record(BubbleHistory(day, 0, now - 8000, 0))
            Thread.sleep(1600)
            assertEquals(0, store.history.count)
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            ui.waitUntil(10000) { store.history.next > System.currentTimeMillis() }
            ui.onNodeWithText(allDay.text).assertDoesNotExist()
            assertEquals(0, store.history.count)
            ui.runOnIdle {
                store.record(BubbleHistory(day, 0, System.currentTimeMillis() + 500, 0))
            }
            ready(allDay.text)
            assertEquals(1, store.history.count)
            shot("bubble-due")
            ui.onNodeWithContentDescription("Pause reminders").performClick()
            waitFor { !store.rule.value.enabled }
            ui.onNodeWithText(allDay.text).assertDoesNotExist()
        } finally {
            store.update(previous)
            store.record(old)
        }
    }

    @Test
    fun previewAndPause() {
        tab("Settings")
        val store = ui.activity.bubbles
        ready("Bubble reminder")
        if (store.rule.value.valid) choose("Edit reminder") else choose("Create reminder")
        fill("Reminder phrase", "Stretch and drink water")
        choose("Serif")
        choose("Up")
        ui.onNodeWithText("Direction").performScrollTo()
        shot("bubble-editor")
        tap("Save and enable")
        waitFor { store.rule.value.enabled }
        assertEquals(BubbleDirection.UP, store.rule.value.direction)
        assertEquals(BubbleFont.BOOK, store.rule.value.font)
        ready("Preview bubble")
        ui.waitForIdle()
        Thread.sleep(600)
        ui.mainClock.autoAdvance = false
        choose("Preview bubble")
        ui.mainClock.advanceTimeBy(1000)
        ui.waitUntil(10000) {
            ui.onAllNodesWithContentDescription("Dismiss reminder")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        shot("bubble")
        ui.onNodeWithContentDescription("Dismiss reminder").performClick()
        ui.mainClock.autoAdvance = true
        waitFor { store.preview.value == null }
        tap("Show reminders")
        waitFor { !store.rule.value.enabled }
        shot("bubble-paused")
        assertEquals(0, store.history.count)
    }
}
