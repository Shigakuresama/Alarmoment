package app.bridgealarm

import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

class ChallengeLibraryTest : ToolFlow() {
    @Test
    fun spanishCardsAndDefaultsStayReachableWithLargeType() {
        val before = engine.defaultTask
        openTool("Challenge library")
        skipGuide()
        switchLocale("es")
        ready("Práctica en silencio")
        fits("Mis frases", 2)
        for (task in Task.entries) {
            val title = task.label()
            val play = hasContentDescription("Practicar " + title)
            reveal(play)
            ui.onNode(play).assertIsDisplayed().assertHasClickAction()
            fits(title, 3)
            val star = hasContentDescription("Reto predeterminado, " + title)
            reveal(star)
            ui.onNode(star).assertIsDisplayed().assertHasClickAction()
            if (task == Task.MEMORY) shot("library-spanish")
        }
        assertEquals(before, engine.defaultTask)
        reveal(hasText("Mis frases"))
        tap("Mis frases")
        ui.onNodeWithText("Mis frases").assertIsSelected()
        tap("Retos")
        ready("Práctica en silencio")
        switchLocale("")
        ready("Silent practice")
    }

    @Test
    fun practiceAndDefaultAreSeparateFromCalendarPhrases() {
        waitFor { engine.data.value.choices.count { it.name == "Plans" } == 2 }
        fun schedule() =
            engine.data.value.alarms.filter { it.active }.associate { it.id to it.fire }
        waitFor { schedule().size >= 2 }
        val before = schedule()
        val original = engine.defaultTask
        openTool("Challenge library")
        skipGuide()
        ready("Silent practice")
        ui.onNodeWithContentDescription("Practice Memory").assertIsDisplayed()
        ui.onNodeWithContentDescription("Practice Phrase").assertIsDisplayed()
        ui.onNodeWithText("River@example.invalid", substring = true).assertDoesNotExist()
        shot("challenge-library")
        ui.onNodeWithContentDescription("Practice Memory").performClick()
        ready("Exit practice")
        skipGuide()
        ready("Match the pairs")
        choose("Exit practice")
        assertEquals(original, engine.defaultTask)
        val other = if (original == Task.MEMORY) Task.PHRASE else Task.MEMORY
        fun makeDefault(task: Task) {
            val label = "Default challenge, " + task.label()
            val match = hasContentDescription(label)
            reveal(match)
            ui.onNode(match).assertIsNotSelected().performClick()
            waitFor { engine.defaultTask == task }
            ui.onNode(match).assertIsSelected()
        }
        makeDefault(other)
        choose("My phrases")
        reveal(hasText("Calendar phrases"))
        for (account in listOf("River", "Forest")) {
            reveal(hasText("Plans · $account@example.invalid", substring = true))
        }
        shot("calendar-phrases")
        reveal(hasText("Challenges"))
        tap("Challenges")
        ready("Silent practice")
        assertEquals(other, engine.defaultTask)
        makeDefault(original)
        assertEquals(before, schedule())
    }
}
