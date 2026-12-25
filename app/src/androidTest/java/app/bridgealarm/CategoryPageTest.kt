package app.bridgealarm

import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

/** Categories for personal alarms, on a phone that never gave access to a calendar. */
class CategoryPageTest : ToolFlow() {
    private val category = "Medicine"
    private val row =
        Alarm(
            "studio-vitamins",
            "Take vitamins",
            System.currentTimeMillis() + 7_200_000L,
            Task.MATH,
            days = 127,
            daily = true,
            clock = "21:15",
        )

    private fun alarm() = engine.data.value.alarms.single { it.id == row.id }

    private fun entry() = engine.data.value.categories.singleOrNull { it.name == category }

    private val choice = hasText(row.title) and isToggleable()

    @Test
    fun aCategoryHoldsAPersonalAlarmWithoutACalendar() {
        check(engine.data.value.sources.isEmpty() && entry() == null)
        val dao = Store.open(ui.activity.createDeviceProtectedStorageContext()).records()
        dao.put(row)
        engine.refresh()
        try {
            waitFor { engine.data.value.alarms.any { it.id == row.id && it.state == State.ARMED } }
            val fire = alarm().fire
            tab("Calendars")
            ready("Create a category")
            // At the top of the page, above the request for calendar access.
            ui.onNodeWithText("Create a category").assertIsDisplayed()
            shot("category-button")
            tap("Create a category")
            ready("New category")
            fill("Category name", category)
            ui.onNodeWithText("None chosen").assertIsDisplayed()
            unfold("Your alarms")
            ui.onNode(choice).performScrollTo().assertIsOff().performClick()
            ui.onNode(choice).assertIsOn()
            ui.onNodeWithText("Optional. Their events", substring = true).assertDoesNotExist()
            shot("category-own-alarms")
            tap("Save category")
            waitFor { engine.data.value.category(alarm())?.name == category }
            assertEquals(fire, alarm().fire)
            assertEquals(State.ARMED, alarm().state)
            reveal(hasText("Your alarms: " + row.title))
            ui.onNodeWithText("No upcoming alarms").assertDoesNotExist()
            shot("category-with-alarm")

            // The same sheet takes the alarm out again and leaves the category.
            tap(category)
            ready("Save category")
            // Closed, the row already names the alarm it holds.
            ui.onNode(hasText("Your alarms") and hasText(row.title)).assertIsDisplayed()
            unfold("Your alarms")
            ui.onNode(choice).performScrollTo().assertIsOn().performClick()
            tap("Save category")
            waitFor { alarm().categoryId.isEmpty() }
            assertNotNull(entry())
            ready("No upcoming alarms")
            assertEquals(fire, alarm().fire)
        } finally {
            entry()?.let { engine.removeCategory(it.id) }
            engine.modify(row.id, true)
            waitFor { entry() == null }
        }
    }
}
