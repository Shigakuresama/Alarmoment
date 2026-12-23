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
            choose("Phrase")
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
        // By event groups the same alarms under their event and follows the same hidden set.
        choose("By event")
        reveal(hasText("Forest hike", substring = true))
        ui.onNodeWithText("River hike", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Unlinked event alarms").assertDoesNotExist()
        shot("filtered-events")
        choose("Agenda")
        assertEquals(before, upcoming().associate { it.id to it.fire })
        tab("Alarms")
        readyHome()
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
        val river = upcoming().single { it.source == choices.first().id }
        val unchanged = upcoming().single { it.id != river.id }
        val sources = engine.data.value.sources.associateBy { it.id }
        ui.onNodeWithText("River hike", substring = true).performScrollTo().performClick()
        readyToAct("Edit this alarm")
        act("Edit this alarm")
        choose("Code + math")
        customAdvance()
        ready("Apply")
        ui.onNodeWithContentDescription("Hours").performTextReplacement("0")
        ui.onNodeWithContentDescription("Minutes").performTextReplacement("0")
        ui.onNodeWithContentDescription("Seconds").performTextReplacement("45")
        ready("Preview · " + ui.activity.stamp(river.start - 45_000))
        assertEquals(before, upcoming().associate { it.id to it.fire })
        tap("Apply")
        ready("45 s early")
        ui.onNodeWithText("Apply to this event").performScrollTo()
        shot("single-event-edit")
        tap("Apply to this event")
        ready("Saved for this event only.")
        shot("single-event-saved")
        val refreshed = java.util.concurrent.atomic.AtomicBoolean()
        engine.refresh { refreshed.set(true) }
        waitFor { refreshed.get() }
        val updated = upcoming().single { it.id == river.id }
        assertTrue(updated.custom)
        assertEquals(State.ARMED, updated.state)
        assertEquals(river.start, updated.start)
        assertEquals(river.start - 45000L, updated.fire)
        assertEquals(45, updated.leadSeconds)
        assertEquals(Task.COMBO, updated.task)
        assertEquals(unchanged.fire, upcoming().single { it.id == unchanged.id }.fire)
        assertEquals(sources, engine.data.value.sources.associateBy { it.id })
    }
}
