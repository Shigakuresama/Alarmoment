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
            ready("Personal alarm")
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
            ui.onNodeWithContentDescription("Custom color").performScrollTo().performClick()
            ready("Pick a color")
            fill("Color code", "#FF8800")
            shot("color-picker")
            tap("Use color")
            ui.onNodeWithContentDescription("Custom color").performScrollTo().assertIsSelected()
            ui.onNodeWithContentDescription("Mint").assertIsNotSelected()
            shot("category-icons")
            tap("Save category")
            waitFor { entry() != null }
            ready("Personal alarm")
            pick("Daily")
            val action = hasText("Save") and isEnabled()
            waitFor { ui.onAllNodes(action).fetchSemanticsNodes().size == 1 }
            ui.onNode(action).performClick()
            waitFor { row()?.state == State.ARMED }
            val alarm = checkNotNull(row())
            val assigned = checkNotNull(entry())
            assertEquals("panda", assigned.glyph)
            assertEquals(parseHexColor("#FF8800"), assigned.tone)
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
        fun view(apply: () -> Unit, expect: String) {
            reveal(hasContentDescription("View and sort"))
            ui.onNodeWithContentDescription("View and sort").performClick()
            ready("Apply view")
            apply()
            tap("Apply view")
            ready(expect)
        }
        fun change(label: String, expect: String = label) = view({ choose(label) }, expect)
        fun group(expect: String) = view({ choose("Group by category") }, expect)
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
            group("Compact · By category")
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
            // Multiple categories share one day. Changing the row style must keep the
            // grouping, its sticky keys and the collapsed set together.
            ready("Collapse all")
            tap("Collapse all")
            ready("Expand all")
            change("Cards", "Cards · By category")
            ready("Expand all")
            ui.onNodeWithContentDescription("Edit Morning train").assertDoesNotExist()
            shot("home-cards-categories")
            group("Cards")
            ui.onNodeWithText("Expand all").assertDoesNotExist()
            reveal(hasContentDescription("Edit Park walk"))
            change("Name (A–Z)", "Cards")
            change("Compact")
            group("Compact · By category")
            ready("Expand all")
            ui.activityRule.scenario.recreate()
            ready("Compact · By category")
            tap("Expand all")
            ready("Collapse all")
            assertEquals("COMPACT", engine.prefs.getString("home.layout", null))
            assertTrue(engine.prefs.getBoolean("home.groupByCategory", false))
            assertTrue(engine.prefs.getBoolean("home.sortName", false))
            reveal(hasContentDescription("Edit Morning train"))
            ui.onNodeWithContentDescription("Edit Morning train").performClick()
            ready("Personal alarm")
            tap("Cancel")
            assertEquals(before, engine.data.value.alarms.associate { it.id to it.fire })
            assertTrue(engine.data.value.alarms.all { it.state == State.ARMED })
            group("Compact")
            change("Next ring time", "Compact")
            change("Cards")
        } finally {
            rows.forEach { engine.modify(it.id, true) }
            engine.removeCategory(ride.id)
            engine.removeCategory(walk.id)
            waitFor { engine.data.value.alarms.none { it.id.startsWith("test-views-") } }
            db.close()
        }
    }

    @Test
    fun anOldByEventViewMovesToCalendarsWithANoticeShownOnce() {
        val prefs = engine.prefs
        val notice = "Event alarms are now grouped in Calendars."
        val hidden = prefs.getStringSet(HIDDEN_CALENDARS, null)?.toSet()
        fun relaunch() = androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java)
        ui.activityRule.scenario.close()
        // What 0.5.8 saved for someone who chose By event, plus an unrelated preference.
        prefs.edit()
            .putString("home.layout", "EVENT")
            .putBoolean("home.sortName", false)
            .remove("home.groupByCategory")
            .remove(EVENTS_MOVED)
            .putStringSet(HIDDEN_CALENDARS, setOf("qa-kept"))
            .commit()
        var scenario = relaunch()
        try {
            readyHome()
            skipGuide()
            reveal(hasText(notice))
            shot("events-moved-notice")
            assertEquals("COMPACT", prefs.getString("home.layout", null))
            assertFalse(prefs.getBoolean("home.groupByCategory", true))
            assertFalse(prefs.getBoolean("home.sortName", true))
            assertEquals(setOf("qa-kept"), prefs.getStringSet(HIDDEN_CALENDARS, null))
            ui.onNodeWithContentDescription("Dismiss").performClick()
            waitFor { ui.onAllNodesWithText(notice).fetchSemanticsNodes().isEmpty() }
            assertFalse(prefs.getBoolean(EVENTS_MOVED, true))
            scenario.close()
            scenario = relaunch()
            readyHome()
            ui.onNodeWithText(notice).assertDoesNotExist()
            assertEquals("COMPACT", prefs.getString("home.layout", null))

            // The other way out: Open Calendars lands on By event and also ends the notice.
            scenario.close()
            prefs.edit().putBoolean(EVENTS_MOVED, true).commit()
            scenario = relaunch()
            readyHome()
            reveal(hasText(notice))
            tap("Open Calendars")
            ready("By event")
            ui.onNodeWithText("By event").assertIsSelected()
            shot("calendars-by-event")
            assertFalse(prefs.getBoolean(EVENTS_MOVED, true))
            tab("Alarms")
            readyHome()
            ui.onNodeWithText(notice).assertDoesNotExist()
        } finally {
            scenario.close()
            prefs.edit()
                .remove(EVENTS_MOVED)
                .putString("home.layout", "CARDS")
                .putBoolean("home.groupByCategory", false)
                .also {
                    if (hidden == null) it.remove(HIDDEN_CALENDARS)
                    else it.putStringSet(HIDDEN_CALENDARS, hidden)
                }
                .commit()
        }
    }
}
