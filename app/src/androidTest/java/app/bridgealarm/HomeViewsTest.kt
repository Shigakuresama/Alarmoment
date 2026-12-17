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
            // Skipping the guide may have scrolled the top bar off a short screen.
            reveal(hasContentDescription("Add alarm"))
            ui.onNodeWithContentDescription("Add alarm").assertIsDisplayed().performClick()
            ready("Manual alarm")
            fill("Label", label)
            val field = ui.onNode(hasSetTextAction() and hasText("Label"))
            field.performImeAction()
            field.assertIsNotFocused()
            choose("Category")
            // DropdownMenu appears in a separate Android window.
            ready("New category")
            ui.onNodeWithText("New category").assertIsDisplayed().performClick()
            fill("Category name", category)
            ui.onNodeWithContentDescription("Leaf").performScrollTo().performClick()
            ui.onNodeWithContentDescription("Leaf").assertIsSelected()
            ui.onNodeWithContentDescription("Mint").performScrollTo().performClick()
            ui.onNodeWithContentDescription("Red panda").performScrollTo().performClick()
            ui.onNodeWithContentDescription("Red panda").assertIsSelected()
            ui.onNodeWithContentDescription("Leaf").assertIsNotSelected()
            shot("category-icons")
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
            assertEquals("panda", assigned.glyph)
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

    @Test
    fun aFilterChangesOnlyTheListAndViewPreferencesSurviveRecreation() {
        val db = Store.open(ui.activity.createDeviceProtectedStorageContext())
        val dao = db.records()
        val ride = Category("qa-travel", "Travel", 1, "plane")
        val walk = Category("qa-walk", "Outdoors", 0, "leaf")
        check(engine.data.value.alarms.isEmpty())
        val start = java.time.LocalDate.now().plusDays(1).atTime(7, 0)
        fun make(i: Int, name: String, category: Category?, task: Task): Alarm {
            val date = start.plusMinutes(i * 37L)
            return Alarm(
                "test-views-$i",
                name,
                date.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
                task,
                clock = date.toLocalTime().toString(),
                categoryId = category?.id.orEmpty(),
            )
        }
        val rows =
            listOf(
                make(0, "Morning train", ride, Task.MEMORY),
                make(1, "Park walk", walk, Task.PHOTO),
                make(2, "Flight check-in", ride, Task.CODE),
                make(3, "Pick up coffee", null, Task.MATH),
            )
        fun change(label: String) {
            reveal(hasContentDescription("View and sort"))
            ui.onNodeWithContentDescription("View and sort").performClick()
            ready("Apply view")
            choose(label)
            tap("Apply view")
            ready(label)
        }
        try {
            skipGuide()
            dao.put(ride)
            dao.put(walk)
            rows.forEach { dao.put(it) }
            engine.refresh()
            waitFor { engine.data.value.alarms.count { it.state == State.ARMED } == 4 }
            val before = engine.data.value.alarms.associate { it.id to it.fire }
            change("Compact")
            ready("Next on this phone")
            shot("home-compact")
            change("By category")
            ready("Outdoors")
            shot("home-categories")
            ui.onNodeWithContentDescription("Filter alarms").performClick()
            ready("Apply filters")
            ui.onNode(hasText("Outdoors") and hasAnyAncestor(isDialog())).performClick()
            shot("home-filter")
            tap("Apply filters")
            ready("Outside this filter · Show all")
            ui.onNodeWithContentDescription("Edit Park walk").assertExists()
            ui.onNodeWithContentDescription("Edit Morning train").assertDoesNotExist()
            shot("home-filtered")
            ui.onNodeWithContentDescription("Clear filters").performClick()
            // Multiple categories share one day. Changing the layout must replace the
            // grouping and its sticky keys together, without losing the collapsed set.
            ready("Collapse all")
            tap("Collapse all")
            ready("Expand all")
            change("By event")
            ui.onNodeWithContentDescription("Edit Morning train").assertExists()
            change("By category")
            ready("Expand all")
            ui.onNodeWithContentDescription("Edit Morning train").assertDoesNotExist()
            change("By event")
            shot("home-events")
            ui.activityRule.scenario.recreate()
            ready("By event")
            ui.onNodeWithContentDescription("Edit Morning train").performClick()
            ready("Manual alarm")
            tap("Cancel")
            assertEquals(before, engine.data.value.alarms.associate { it.id to it.fire })
            assertTrue(engine.data.value.alarms.all { it.state == State.ARMED })
            change("Cards")
        } finally {
            rows.forEach { engine.modify(it.id, true) }
            engine.removeCategory(ride.id)
            engine.removeCategory(walk.id)
            waitFor { engine.data.value.alarms.none { it.id.startsWith("test-views-") } }
            db.close()
        }
    }
}
