package app.bridgealarm

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

class StudioBubblesTest : ToolFlow() {
    private fun assertPreviewVisible(text: String) {
        val samples = ui.onAllNodesWithText(text).filter(!hasSetTextAction())
        assertTrue(
            "The example must stay visible while adjusting opacity",
            samples.fetchSemanticsNodes().indices.any { samples[it].isDisplayed() },
        )
    }

    @Test
    fun independentMessagesStylesPauseAndRemoval() {
        val store = ui.activity.bubbles
        check(store.reminders.value.isEmpty())
        val water = "Refill your water"
        val walk = "Take a walk"
        try {
            openTool("Bubble reminder")
            skipGuide()
            choose("Create reminder")
            fill("Reminder phrase", water)
            ui.onNodeWithContentDescription("Color cycle").performScrollTo().performClick()
            choose("XL")
            choose("Shimmer")
            shot("bubbles-style")
            val opacity = ui.onNodeWithContentDescription("Bubble opacity")
            opacity.performScrollTo()
            opacity.performSemanticsAction(SemanticsActions.SetProgress) { it(25f) }
            shot("bubbles-minimum")
            assertPreviewVisible(water)
            opacity.assertIsDisplayed()
            opacity.performSemanticsAction(SemanticsActions.SetProgress) { it(100f) }
            shot("bubbles-opaque")
            assertPreviewVisible(water)
            opacity.performSemanticsAction(SemanticsActions.SetProgress) { it(25f) }
            tap("Test")
            ready("Bubble preview")
            tap("Replay")
            shot("bubble-preview")
            tap("Done")
            ready("Save and enable")
            assertTrue(store.reminders.value.isEmpty())
            tap("Save and enable")
            ready("1 active")
            val first = store.reminders.value.single()
            assertEquals(water, first.rule.text)
            assertEquals(BubbleColor.AURORA, first.rule.color)
            assertEquals(BubbleSize.XL, first.rule.size)
            assertEquals(25, first.rule.opacity)
            assertEquals(BubbleEffect.SHIMMER, first.rule.effect)
            choose("Add reminder")
            fill("Reminder phrase", walk)
            ui.onNodeWithContentDescription("Ocean").performScrollTo().performClick()
            choose("Small")
            choose("Pulse")
            tap("Save and enable")
            ready("2 active")
            val second = store.reminders.value.single { it.id != first.id }
            assertEquals(BubbleColor.OCEAN, second.rule.color)
            assertEquals(BubbleSize.SMALL, second.rule.size)
            assertEquals(BubbleEffect.PULSE, second.rule.effect)
            ui.activityRule.scenario.recreate()
            ready("2 active")
            shot("bubbles-list")
            ui.onAllNodesWithText("Show reminders")[0].performScrollTo().performClick()
            ready("1 active")
            assertFalse(store.current(first.id)!!.rule.enabled)
            assertTrue(store.current(second.id)!!.rule.enabled)
            ui.onNodeWithContentDescription("Remove $water").performScrollTo().performClick()
            ready("Delete reminder?")
            tap("Delete")
            waitFor { store.current(first.id) == null }
            assertEquals(walk, store.reminders.value.single().rule.text)
            assertEquals(second.rule, BubbleStore(ui.activity).current(second.id)!!.rule)
        } finally {
            ui.runOnIdle {
                store.reminders.value
                    .filter { it.rule.text in setOf(water, walk) }
                    .forEach { store.delete(it.id) }
            }
        }
    }
}
