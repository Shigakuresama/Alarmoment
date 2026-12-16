package app.bridgealarm

import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

/** The runner adds two different LOCAL accounts with one test event each. */
class StudioCalendarsTest : ToolFlow() {
    @Test
    fun multipleCalendarsHideAndReopenWithoutLosingAlarms() {
        val labels = listOf("River", "Forest")
        waitFor {
            labels.all { name -> engine.data.value.choices.any { it.name == name && it.sync } }
        }
        val choices = labels.map { name -> engine.data.value.choices.single { it.name == name } }
        assertEquals(2, choices.map { it.account }.distinct().size)
        val ids = choices.map { it.id }.toSet()
        assertEquals(2, ids.size)
        tab("Calendars")
        ready("Categories")
        skipGuide()
        if (ui.onAllNodesWithText("Hidden · 1").fetchSemanticsNodes().isNotEmpty()) {
            choose("Hidden · 1")
            choose("Show all")
            tap("Done")
        }
        fun upcoming() = engine.data.value.alarms.filter { it.active && it.source in ids }
        for (choice in choices) {
            if (engine.data.value.sources.any { it.id == choice.id }) continue
            reveal(hasText(choice.name))
            tap(choice.name)
            choose("Prefix")
            ready("1 matching alarm")
            choose("Connect calendar")
            ready("Confirm rule")
            tap("Confirm rule")
            waitFor { upcoming().any { it.source == choice.id } }
        }
        waitFor { upcoming().size == 2 }
        val before = upcoming().associate { it.id to it.fire }
        tab("Calendars")
        reveal(hasText("Manage calendars"))
        shot("connected-calendars")
        tap("Manage calendars")
        ready("Show calendars")
        ui.onNode(hasText("River") and isToggleable()).performScrollTo().performClick()
        ready("Hidden")
        shot("hide-calendar")
        tap("Done")
        ready("Hidden · 1")
        ui.onNodeWithText("River").assertDoesNotExist()
        ui.activityRule.scenario.recreate()
        ready("Hidden · 1")
        choose("Agenda")
        reveal(hasText("Forest hike", substring = true))
        ui.onNodeWithText("River hike", substring = true).assertDoesNotExist()
        shot("filtered-agenda")
        assertEquals(before, upcoming().associate { it.id to it.fire })
        tab("Alarms")
        ready("Tools")
        reveal(hasText("River hike", substring = true))
        ui.onNodeWithText("River hike", substring = true).assertIsDisplayed()
        tab("Calendars")
        ready("Hidden · 1")
        choose("Hidden · 1")
        choose("Show all")
        tap("Done")
        reveal(hasText("River hike", substring = true))
        reveal(hasText("Forest hike", substring = true))
        assertEquals(before, upcoming().associate { it.id to it.fire })
        shot("combined-agenda")
    }
}
