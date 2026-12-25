package app.bridgealarm

import androidx.compose.ui.test.*
import androidx.lifecycle.Lifecycle
import org.junit.Assert.*
import org.junit.Test

class BubbleTest : ToolFlow() {
    private val example = "isolated-bubble"
    private val BubbleStore.history
        get() = current(example)?.history ?: BubbleHistory()

    private val BubbleStore.sampleRule
        get() = current(example)?.rule ?: BubbleRule()

    private fun BubbleStore.record(value: BubbleHistory) = record(example, value)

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
        check(store.current(example) == null)
        val outside = store.outside.value
        try {
            ui.runOnIdle { store.setOutside(false) }
            block(store)
        } finally {
            ui.mainClock.autoAdvance = true
            ui.runOnIdle {
                store.delete(example)
                if (outside) store.setOutside(true)
            }
        }
    }

    @Test
    fun dueOnlyWhenInUse() = isolated { store ->
        val scenario = ui.activityRule.scenario
        ui.runOnIdle { store.update(example, sample) }
        ui.waitUntil(10000) { store.history.next > 0 }
        scenario.moveToState(Lifecycle.State.CREATED)
        // A stale reminder must not be consumed while stopped or replayed on resume.
        val missed = BubbleHistory(System.currentTimeMillis() - BubblePolicy.GRACE - 500)
        store.record(missed)
        Thread.sleep(1200)
        assertEquals(missed, store.history)
        scenario.moveToState(Lifecycle.State.RESUMED)
        ui.waitUntil(10000) { store.history.next > System.currentTimeMillis() }
        ui.onNodeWithText(sample.text).assertDoesNotExist()
        assertEquals(0L, store.history.shown)
        // Android can resume the activity before the transition window leaves. Verify
        // the real focus hand-off in both directions instead of accepting any lost focus.
        val activity = ui.activity
        awaitMainWindow(activity)
        val cover = ui.runOnUiThread { android.app.Dialog(activity).apply { show() } }
        try {
            ui.waitUntil("Reminder covered by the test dialog", 20000L) {
                ui.runOnUiThread {
                    cover.window?.decorView?.hasWindowFocus() == true && !activity.hasWindowFocus()
                }
            }
            val covered = System.currentTimeMillis() + 400
            ui.runOnIdle { store.record(BubbleHistory(covered)) }
            waitFor { store.history.next > covered }
            assertEquals(0L, store.history.shown)
            ui.onNodeWithText(sample.text).assertDoesNotExist()
        } finally {
            ui.runOnUiThread { cover.dismiss() }
        }
        awaitMainWindow(activity)
        val before = store.shownToday.value.on(System.currentTimeMillis())[example] ?: 0
        val due = System.currentTimeMillis() + 400
        ui.runOnIdle { store.record(BubbleHistory(due)) }
        waitFor { store.history.next > due }
        if (BubbleAccess.supported) {
            // Bubbles belong on the phone screen. Alarmoment itself skips the occurrence.
            ui.onNodeWithText(sample.text).assertDoesNotExist()
            assertEquals(0L, store.history.shown)
            assertEquals(before, store.shownToday.value.on(System.currentTimeMillis())[example] ?: 0)
        } else {
            ready(sample.text, 5000)
            assertTrue(store.history.shown > 0)
            waitFor { (store.shownToday.value.on(System.currentTimeMillis())[example] ?: 0) == before + 1 }
        }
        shot("bubble-due")
    }

    @Test
    fun backgroundedDuringAnotherBubbleSkipsTheReservedReminder() = isolated { store ->
        val scenario = ui.activityRule.scenario
        val second = "isolated-following"
        check(store.current(second) == null)
        try {
            scenario.moveToState(Lifecycle.State.CREATED)
            val now = System.currentTimeMillis()
            val start = now - 10_000
            // The slow first bubble leaves a 21-second gap before another one can appear.
            store.update(example, sample.copy(speedPercent = 50))
            store.update(second, sample.copy(text = "Read a page"))
            store.record(BubbleHistory(start))
            store.record(second, BubbleHistory(start + 3_000))
            assertEquals(example, store.tick(true, start)?.id)
            assertEquals(start + 21_000, store.current(second)!!.history.next)
            scenario.moveToState(Lifecycle.State.RESUMED)
            val next = store.current(second)!!.history
            assertEquals(0L, next.shown)
            assertTrue("Do not show the missed reminder on return", next.next > now + 45_000)
            assertEquals(next, BubbleStore(ui.activity.applicationContext).current(second)?.history)
        } finally {
            store.delete(second)
            scenario.moveToState(Lifecycle.State.RESUMED)
        }
    }

    @Test
    fun previewAndPause() = isolated { store ->
        ui.runOnIdle { store.update(example, sample.copy(enabled = false)) }
        tab("Bubbles")
        ready("Bubble reminders")
        ready("Test bubble")
        val original = store.history
        choose("Test bubble")
        ready("Bubble preview")
        ui.onNodeWithText("Bubble preview").assertIsDisplayed()
        tap("Replay")
        shot("bubble-test-paused")
        tap("Done")
        waitFor { ui.onAllNodesWithText("Bubble preview").fetchSemanticsNodes().isEmpty() }
        assertFalse(store.sampleRule.enabled)
        assertEquals(original, store.history)

        choose("Edit reminder")
        fill("Reminder phrase", "Stretch and drink water")
        tap("Test")
        ready("Bubble preview")
        shot("bubble-editor-test")
        tap("Done")
        ready("Save and enable")
        assertEquals(sample.text, store.sampleRule.text)
        assertEquals(original, store.history)

        fill("Every", "0")
        ui.onNodeWithText("Save and enable").assertIsNotEnabled()
        fill("Every", "15")
        // The detailed look controls sit under Customize, below the style presets.
        choose("Customize")
        choose("Serif")
        choose("Up")
        shot("bubble-style")
        tap("Save and enable")
        waitFor { store.sampleRule.enabled }
        assertEquals(15, store.sampleRule.every)
        assertEquals(BubbleFrequency.FIXED, store.sampleRule.frequency)
        assertEquals(BubbleDirection.UP, store.sampleRule.direction)
        assertEquals(BubbleFont.BOOK, store.sampleRule.font)
        assertEquals("Stretch and drink water", store.sampleRule.text)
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
        waitFor { !store.sampleRule.enabled }
        shot("bubble-paused")
    }

    @Test
    fun randomIntervalSurvivesReopen() = isolated { store ->
        ui.runOnIdle { store.update(example, sample.copy(frequency = BubbleFrequency.RANDOM)) }
        tab("Bubbles")
        ready("Bubble reminders")
        ready("Edit reminder")
        choose("Edit reminder")
        fill("Minimum", "8")
        fill("Maximum", "8")
        ui.onNodeWithText("Save and enable").assertIsNotEnabled()
        fill("Maximum", "22")
        ui.onNodeWithText("Save and enable").assertIsEnabled()
        tap("Save and enable")
        waitFor { store.sampleRule.minimum == 8 && store.sampleRule.maximum == 22 }
        val saved = store.history
        assertTrue(saved.next - System.currentTimeMillis() in 470000L..1320000L)
        val reopened = BubbleStore(ui.activity.applicationContext)
        assertEquals(store.sampleRule, reopened.sampleRule)
        assertEquals(saved, reopened.history)
        shot("bubble-random")
    }
}
