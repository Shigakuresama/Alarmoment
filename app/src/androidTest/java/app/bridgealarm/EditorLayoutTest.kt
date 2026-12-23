package app.bridgealarm

import android.view.View
import android.widget.TimePicker
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.withId
import java.time.DayOfWeek
import org.junit.Assert.*
import org.junit.Test

class EditorLayoutTest : ToolFlow() {
    private fun readyToSave(text: String) {
        // Smart phrases are resolved off the UI thread after each name change.
        waitFor { ui.onAllNodes(hasText(text) and isEnabled()).fetchSemanticsNodes().size == 1 }
        ui.onNodeWithText(text).assertIsDisplayed().assertIsEnabled()
    }

    private fun openEditor() {
        skipGuide()
        ui.onNodeWithContentDescription("Add alarm")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        ready("Manual alarm")
        skipGuide()
    }

    @Test
    fun selectAClockAndRepeatKeepTheDraftAndCancelCleanly() {
        val before = engine.data.value.alarms
        openEditor()
        ui.onNodeWithText("Change time").assertHeightIsAtLeast(48.dp).performClick()
        onView(isAssignableFrom(TimePicker::class.java))
            .perform(
                object : ViewAction {
                    override fun getDescription() = "Set 06:25 on the Android clock"

                    override fun getConstraints() = isAssignableFrom(TimePicker::class.java)

                    override fun perform(controller: UiController, view: View) {
                        val picker = view as TimePicker
                        picker.hour = 6
                        picker.minute = 25
                        controller.loopMainThreadUntilIdle()
                    }
                },
            )
        onView(withId(android.R.id.button1)).perform(click())
        val clock = ui.activity.time(nextDayTime("06:25", System.currentTimeMillis()))
        ready(clock)
        val save = ui.onNodeWithText("Save")
        readyToSave("Save")
        save.assertHeightIsAtLeast(48.dp)
        ui.onNode(hasText("Custom") and !hasTestTag(ADVANCE_CUSTOM)).performScrollTo().performClick()
        ready("Select at least one day.")
        save.assertIsNotEnabled()
        val monday = ui.onNodeWithText(DayOfWeek.MONDAY.shortName())
        val friday = ui.onNodeWithText(DayOfWeek.FRIDAY.shortName())
        friday.performScrollTo()
        val originalColumn = friday.getUnclippedBoundsInRoot().left
        monday.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).assertIsOff().performClick()
        monday.assertIsOn()
        assertEquals(originalColumn, friday.getUnclippedBoundsInRoot().left)
        choose(DayOfWeek.WEDNESDAY.shortName())
        ui.onNodeWithText("Manual alarm").performScrollTo()
        shot("editor-clock")
        val name = "Swimming"
        val field = hasSetTextAction() and hasText("Label")
        ui.onNode(field).performScrollTo().performClick()
        ui.onNode(field).performTextReplacement(name)
        readyToSave("Save")
        ui.onNode(field).performImeAction()
        ui.onNode(field).assertTextContains(name)
        val memory = ui.onNodeWithText("Memory")
        memory.performScrollTo().assertHeightIsAtLeast(48.dp)
        val left = memory.getUnclippedBoundsInRoot().left
        memory.performClick().assertIsSelected()
        assertEquals(left, memory.getUnclippedBoundsInRoot().left)
        ui.onNodeWithText("Challenge").performScrollTo()
        shot("editor-challenges")
        ui.activityRule.scenario.recreate()
        ready("Manual alarm")
        ui.onNode(field).assertTextContains(name)
        ui.onNodeWithText("Memory").assertIsSelected()
        ui.onNodeWithText(clock).assertExists()
        readyToSave("Save")
        ui.onNodeWithText("Cancel").assertHeightIsAtLeast(48.dp).performClick()
        readyHome()
        assertEquals(before.map { it.id }, engine.data.value.alarms.map { it.id })
    }

    /** Otherwise the keyboard covers the choice, and the page jumps back to the name later. */
    @Test
    fun choosingSomethingElseEndsTyping() {
        openEditor()
        val name = hasSetTextAction() and hasText("Label")
        fun endsTyping(choice: () -> Unit) {
            ui.onNode(name).performScrollTo().performClick().assertIsFocused()
            choice()
            ui.onNode(name).assertIsNotFocused()
        }
        endsTyping { pick("Phrase") }
        endsTyping { pick("Fixed phrase") }
        endsTyping {
            val sound = hasText("Default · ", substring = true) and hasClickAction()
            ui.onNode(sound).performScrollTo().performClick()
            ready("Sounds")
            ui.onNodeWithContentDescription("Close").performClick()
        }
        endsTyping {
            choose("After the alarm")
            ready("Say the time and alarm title")
            tap("Done")
        }
        tap("Cancel")
        readyHome()
    }

    @Test
    fun spanishEditorKeepsActionsVisibleWithTheKeyboard() {
        switchLocale("es")
        readyHome()
        if (ui.onAllNodesWithText("Omitir").fetchSemanticsNodes().isNotEmpty()) choose("Omitir")
        ui.onNodeWithContentDescription("Añadir alarma")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        ready("Alarma manual")
        if (ui.onAllNodesWithText("Omitir").fetchSemanticsNodes().isNotEmpty()) choose("Omitir")
        ready("Cambiar hora")
        shot("editor-es")
        fits("Cambiar hora", 2)
        fits("Guardar", 2)
        fits("Cancelar", 2)
        choose("Diaria")
        val label = hasSetTextAction() and hasText("Nombre")
        ui.onNode(label).performScrollTo().performClick()
        ui.onNode(label).performTextReplacement("Caminar")
        ui.onNode(label).assertIsFocused()
        readyToSave("Guardar")
        val field = ui.onNode(label)
        val actions = listOf(ui.onNodeWithText("Guardar"), ui.onNodeWithText("Cancelar"))
        // The editor is a separate edge-to-edge window. Read its IME insets, not the activity's.
        fun keyboardTop(): Int? {
            val root = field.fetchSemanticsNode().root as? ViewRootForTest ?: return null
            return ui.runOnUiThread {
                val decor = root.view.rootView
                val insets = ViewCompat.getRootWindowInsets(decor) ?: return@runOnUiThread null
                val ime = WindowInsetsCompat.Type.ime()
                val height = insets.getInsets(ime).bottom
                if (insets.isVisible(ime) && height > 0) decor.height - height else null
            }
        }

        fun editorVisible(): Boolean {
            val top = keyboardTop() ?: return false
            val input = field.fetchSemanticsNode()
            val bounds = input.boundsInWindow
            if (!field.isDisplayed() || bounds.top < 0 || bounds.height + 1 < input.size.height)
                return false
            return actions.all { action ->
                val node = action.fetchSemanticsNode()
                val button = node.boundsInWindow
                action.isDisplayed() &&
                    bounds.bottom <= button.top &&
                    button.bottom <= top + 1 &&
                    button.height + 1 >= node.size.height
            }
        }
        ui.waitUntil("Alarm editor opens the on-screen keyboard", 10000) { keyboardTop() != null }
        ui.waitUntil("Name, Save and Cancel are clear of the keyboard", 5000) { editorVisible() }
        shot("editor-keyboard")
        assertTrue("Keep both actions and the name above the open keyboard", editorVisible())
        ui.onNode(label).performImeAction()
        ui.onNode(label).assertTextContains("Caminar")
        ui.onNodeWithText("Categoría").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Cancelar").performClick()
        readyHome()
        switchLocale("")
        readyHome()
    }
}
