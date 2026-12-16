package app.bridgealarm

import androidx.compose.ui.test.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class StudioAssistantTest : ToolFlow() {
    @Test
    fun mixedLanguageChangesRequireExplicitSaveAndKeepTomorrow() {
        val original = engine.data.value.alarms.map { it.id }.toSet()
        val target = LocalDate.now().plusDays(1).toEpochDay()
        openTool("Alarm assistant")
        skipGuide()
        fill("Describe an alarm", "Tomorrow at 8")
        ui.onNodeWithContentDescription("Send request").performClick()
        ready("Morning or evening?")
        choose("AM")
        ready("Draft · not scheduled")
        fill("Change my draft", "8:30 AM")
        ui.onNodeWithContentDescription("Send request").performClick()
        ready("Draft · not scheduled")
        fill("Change my draft", "45 minutos antes")
        ui.onNodeWithContentDescription("Send request").performClick()
        choose("Use memory")
        ready("Memory")
        ui.activityRule.scenario.recreate()
        shot("assistant-recreated")
        ready("Review alarm")
        assertEquals(original, engine.data.value.alarms.map { it.id }.toSet())
        shot("smart-draft")
        choose("Review alarm")
        ready("Manual alarm")
        fill("Label", "Wake up with friends")
        shot("review-date")
        assertEquals(original, engine.data.value.alarms.map { it.id }.toSet())
        tap("Save")
        fun added() = engine.data.value.alarms.singleOrNull { it.id !in original }
        waitFor { added()?.active == true }
        val saved = checkNotNull(added())
        try {
            assertEquals("07:45", saved.clock)
            assertEquals(Task.MEMORY, saved.task)
            assertEquals(target, saved.scheduledDay)
            assertEquals(target, saved.fire.localDay())
            ready("Tools")
            shot("scheduled-smart-alarm")
        } finally {
            engine.enabled(saved.id, false)
            waitFor { added()?.state == State.PAUSED }
        }
    }
}
