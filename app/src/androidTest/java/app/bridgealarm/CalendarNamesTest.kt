package app.bridgealarm

import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

/** On an empty test phone, two accounts called their calendar "Plans". */
class CalendarNamesTest : ToolFlow() {
    @Test
    fun chooseOneOfTwoCalendarsWithTheSameName() {
        waitFor { engine.data.value.choices.count { it.name == "Plans" } == 2 }
        val plans = engine.data.value.choices.filter { it.name == "Plans" }
        val river = plans.single { it.account == "River@example.invalid" }
        val forest = plans.single { it.account == "Forest@example.invalid" }
        val ids = setOf(river.id, forest.id)
        fun times() =
            engine.data.value.alarms
                .filter { it.active && it.source in ids }
                .associate { it.id to it.fire }
        waitFor { times().size == 2 }
        val before = times()
        assertNotEquals(river.id, forest.id)
        tab("Calendars")
        ready("Categories")
        skipGuide()
        reveal(hasText("Create a category"))
        tap("Create a category")
        ready("New category")
        val one = hasText(river.account) and hasText("Plans") and isToggleable()
        val other = hasText(forest.account) and hasText("Plans") and isToggleable()
        ui.onNode(one).performScrollTo().assertIsOff().performClick()
        ui.onNode(other).performScrollTo().assertIsOff()
        ui.onNode(one).assertIsOn()
        shot("calendar-names")
        fill("Category name", "Outdoor plans")
        tap("Save category")
        waitFor { engine.data.value.category(river.id)?.name == "Outdoor plans" }
        assertNull(engine.data.value.category(forest.id))
        assertEquals(before, times())
        reveal(hasText("Agenda"))
        tap("Agenda")
        reveal(hasText("Plans · " + river.account, substring = true))
        reveal(hasText("Plans · " + forest.account, substring = true))
        shot("names-in-agenda")
        assertEquals(before, times())

        tab("Alarms")
        skipGuide()
        reveal(hasContentDescription("View and sort"))
        ui.onNodeWithContentDescription("View and sort").performClick()
        ready("Apply view")
        choose("Compact")
        tap("Apply view")
        ready("Compact")
        reveal(hasText("Outdoor plans · Plans", substring = true))
        ui.onNodeWithText("Outdoor plans · Plans · Outdoor plans", substring = true)
            .assertDoesNotExist()
        ui.onNodeWithText(river.account, substring = true).assertDoesNotExist()
        ui.onNodeWithText(forest.account, substring = true).assertDoesNotExist()
        shot("compact-calendars")
        assertEquals(before, times())
    }
}
