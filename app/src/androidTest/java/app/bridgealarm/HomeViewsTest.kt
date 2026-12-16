package app.bridgealarm

import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

class HomeViewsTest : ToolFlow() {
    @Test
    fun anAlarmCanGetANewCategoryWithoutConnectingACalendar() {
        val label = "Morning train"
        val category = "Commuting"
        fun row() = engine.data.value.alarms.singleOrNull { it.title == label }
        fun entry() = engine.data.value.categories.singleOrNull { it.name == category }
        val original = engine.data.value.sources
        check(row() == null && entry() == null)
        try {
            skipGuide()
            ui.onNodeWithContentDescription("Add alarm").performClick()
            ready("Manual alarm")
            fill("Label", label)
            choose("Category")
            tap("New category")
            fill("Category name", category)
            ui.onNodeWithContentDescription("Leaf").performScrollTo().performClick()
            ui.onNodeWithContentDescription("Mint").performScrollTo().performClick()
            tap("Save category")
            waitFor { entry() != null }
            ready("Manual alarm")
            choose("Daily")
            val action = hasText("Save") and isEnabled()
            waitFor { ui.onAllNodes(action).fetchSemanticsNodes().size == 1 }
            ui.onNode(action).performClick()
            waitFor { row()?.state == State.ARMED }
            val alarm = checkNotNull(row())
            val assigned = checkNotNull(entry())
            assertEquals(assigned, engine.data.value.category(alarm))
            assertEquals(original, engine.data.value.sources)
            reveal(hasText(category, substring = true))
            shot("personal-category")
            engine.saveCategory(assigned.copy(name = "Travel"), emptySet())
            waitFor { engine.data.value.category(alarm)?.name == "Travel" }
            assertEquals(alarm.fire, row()?.fire)
            engine.removeCategory(assigned.id)
            waitFor { row()?.categoryId == "" }
            assertNull(engine.data.value.category(checkNotNull(row())))
            assertEquals(alarm.fire, row()?.fire)
            assertEquals(State.ARMED, row()?.state)
        } finally {
            row()?.let { engine.modify(it.id, true) }
            entry()?.let { engine.removeCategory(it.id) }
            waitFor { row() == null && entry() == null }
        }
    }
}
