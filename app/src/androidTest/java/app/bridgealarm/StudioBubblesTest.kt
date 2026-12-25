package app.bridgealarm

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

class StudioBubblesTest : ToolFlow() {
    private fun setMessageAndColor(text: String, color: String) {
        val label = "Reminder phrase"
        fill(label, text)
        // Finish text entry before scrolling. The keyboard and the pinned sample resize the
        // editor, so verify the actual selection separately from the subsequent save.
        val field = ui.onNode(hasSetTextAction() and hasText(label))
        field.performImeAction()
        field.assertTextContains(text).assertIsNotFocused()
        // Every new editor starts with the detailed controls folded under Customize.
        choose("Customize")
        val choice = ui.onNodeWithContentDescription(color)
        choice.performScrollTo().assertIsDisplayed().assertIsNotSelected()
        choice.performClick().assertIsSelected()
        ui.onNodeWithText("Color · $color").assertExists()
    }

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
            openTool("Bubble reminders")
            skipGuide()
            choose("Create reminder")
            setMessageAndColor(water, "Color cycle")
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
            val textOpacity = ui.onNodeWithContentDescription("Text opacity")
            // The slider stops at the 70 % readability floor.
            textOpacity.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) {
                it(35f)
            }
            ui.onNodeWithText("70%").assertExists()
            assertPreviewVisible(water)
            shot("bubbles-faded-text")
            textOpacity.performSemanticsAction(SemanticsActions.SetProgress) { it(70f) }
            opacity.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) {
                it(25f)
            }
            val speed = ui.onNodeWithContentDescription("Animation speed")
            speed.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(50f) }
            assertPreviewVisible(water)
            shot("bubbles-speed")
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
            assertEquals(70, first.rule.textOpacity)
            assertEquals(50, first.rule.speedPercent)
            assertEquals(first.rule, BubbleStore(ui.activity).current(first.id)!!.rule)
            assertEquals(BubbleEffect.SHIMMER, first.rule.effect)
            choose("Add reminder")
            // Ocean is already the Soft pill default, so pick a different color.
            setMessageAndColor(walk, "Forest")
            choose("Small")
            choose("Pulse")
            speed.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) {
                it(200f)
            }
            ui.onNodeWithContentDescription("Forest").assertIsSelected()
            tap("Save and enable")
            ready("2 active")
            val second = store.reminders.value.single { it.id != first.id }
            assertEquals(BubbleColor.FOREST, second.rule.color)
            assertEquals(second.rule, BubbleStore(ui.activity).current(second.id)!!.rule)
            // New reminders start from the Soft pill preset.
            assertEquals(95, second.rule.textOpacity)
            assertEquals(200, second.rule.speedPercent)
            assertEquals(BubbleSize.SMALL, second.rule.size)
            assertEquals(BubbleEffect.PULSE, second.rule.effect)
            ui.activityRule.scenario.recreate()
            ready("2 active")
            fits("2 active", 1)
            fits("Add reminder", 2)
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
