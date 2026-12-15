package app.bridgealarm

import androidx.compose.ui.test.*
import androidx.lifecycle.Lifecycle
import org.junit.Assert.*
import org.junit.Test

class BubbleTest : PhoneFlow() {
    private val sample =
        BubbleRule(
            text = "Time for a break",
            from = 0,
            until = 0,
            enabled = true,
            direction = BubbleDirection.STILL,
            frequency = BubbleFrequency.FIXED,
            every = 1,
        )

    private fun isolated(block: (BubbleStore) -> Unit) {
        val store = ui.activity.bubbles
        val previous = store.rule.value
        val old = store.history
        val outside = store.outside.value
        try {
            ui.runOnIdle { store.setOutside(false) }
            block(store)
        } finally {
            ui.mainClock.autoAdvance = true
            ui.runOnIdle {
                store.update(previous)
                store.record(old)
                if (outside) store.setOutside(true)
            }
        }
    }

    @Test
    fun dueOnlyWhenInUse() = isolated { store ->
        val scenario = ui.activityRule.scenario
        ui.runOnIdle { store.update(sample) }
        ui.waitUntil(10000) { store.history.next > 0 }
        scenario.moveToState(Lifecycle.State.CREATED)
        store.record(BubbleHistory(System.currentTimeMillis() - 500))
        Thread.sleep(1200)
        assertEquals(0L, store.history.shown)
        scenario.moveToState(Lifecycle.State.RESUMED)
        ui.waitUntil(10000) { store.history.next > System.currentTimeMillis() }
        ui.onNodeWithText(sample.text).assertDoesNotExist()
        assertEquals(0L, store.history.shown)
        ui.runOnIdle { store.record(BubbleHistory(System.currentTimeMillis() + 400)) }
        ready(sample.text, 5000)
        assertTrue(store.history.shown > 0)
        shot("bubble-due")
        ui.onNodeWithContentDescription("Pause reminders").performClick()
        waitFor { !store.rule.value.enabled }
        ui.onNodeWithText(sample.text).assertDoesNotExist()
        assertEquals(0L, store.history.next)
    }

    @Test
    fun previewAndPause() = isolated { store ->
        ui.runOnIdle { store.update(sample.copy(enabled = false)) }
        tab("Settings")
        ready("Bubble reminder")
        choose("Bubble reminder")
        ready("Test bubble")
        val original = store.history
        choose("Test bubble")
        ready("Bubble preview")
        ui.onNodeWithText("Bubble preview").assertIsDisplayed()
        tap("Replay")
        shot("bubble-test-paused")
        tap("Done")
        waitFor { ui.onAllNodesWithText("Bubble preview").fetchSemanticsNodes().isEmpty() }
        assertFalse(store.rule.value.enabled)
        assertEquals(original, store.history)

        choose("Edit reminder")
        fill("Reminder phrase", "Stretch and drink water")
        tap("Test")
        ready("Bubble preview")
        shot("bubble-editor-test")
        tap("Done")
        ready("Save and enable")
        assertEquals(sample.text, store.rule.value.text)
        assertEquals(original, store.history)

        fill("Every", "0")
        ui.onNodeWithText("Save and enable").assertIsNotEnabled()
        fill("Every", "15")
        choose("Serif")
        choose("Up")
        shot("bubble-style")
        tap("Save and enable")
        waitFor { store.rule.value.enabled }
        assertEquals(15, store.rule.value.every)
        assertEquals(BubbleFrequency.FIXED, store.rule.value.frequency)
        assertEquals(BubbleDirection.UP, store.rule.value.direction)
        assertEquals(BubbleFont.BOOK, store.rule.value.font)
        assertEquals("Stretch and drink water", store.rule.value.text)
        assertTrue(store.history.next - System.currentTimeMillis() in 865000L..900000L)
        val next = store.history.next
        ready("Test bubble")
        choose("Test bubble")
        ready("Bubble preview")
        tap("Replay")
        ui.onNodeWithContentDescription("Dismiss reminder").performClick()
        ready("Show reminders")
        assertEquals(next, store.history.next)
        tap("Show reminders")
        waitFor { !store.rule.value.enabled }
        shot("bubble-paused")
    }

    @Test
    fun randomIntervalSurvivesReopen() = isolated { store ->
        ui.runOnIdle { store.update(sample.copy(frequency = BubbleFrequency.RANDOM)) }
        tab("Settings")
        ready("Bubble reminder")
        choose("Bubble reminder")
        ready("Edit reminder")
        choose("Edit reminder")
        fill("Minimum", "8")
        fill("Maximum", "8")
        ui.onNodeWithText("Save and enable").assertIsNotEnabled()
        fill("Maximum", "22")
        ui.onNodeWithText("Save and enable").assertIsEnabled()
        tap("Save and enable")
        waitFor { store.rule.value.minimum == 8 && store.rule.value.maximum == 22 }
        val saved = store.history
        assertTrue(saved.next - System.currentTimeMillis() in 470000L..1320000L)
        val reopened = BubbleStore(ui.activity.applicationContext)
        assertEquals(store.rule.value, reopened.rule.value)
        assertEquals(saved, reopened.history)
        shot("bubble-random")
    }
}
