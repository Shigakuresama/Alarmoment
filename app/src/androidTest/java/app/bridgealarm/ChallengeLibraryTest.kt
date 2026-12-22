package app.bridgealarm

import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

class ChallengeLibraryTest : ToolFlow() {
    @Test
    fun practiceADraftWithoutReplacingTheSavedPhrase() {
        // The debug variant exposes its own opt-in feature switch on disposable test phones.
        val testing = engine.access.value == Access.TEST
        val previous = engine.phrase
        val alarms = engine.data.value.alarms.associate { it.id to it.fire }
        try {
            engine.preview(true)
            openTool("Challenge library")
            skipGuide()
            choose("My phrases")
            val name = "New alarm phrase"
            val save = "Save phrase"
            val tryIt = "Practice phrase"
            reveal(hasText(name))
            fill(name, "\u200B")
            ui.onNodeWithText(save).assertIsNotEnabled()
            ui.onNodeWithText(tryIt).assertIsNotEnabled()
            val sample = "Good morning  🌅"
            fill(name, sample)
            reveal(hasText("Challenges"))
            tap("Challenges")
            ready("Silent practice")
            choose("My phrases")
            reveal(hasText(sample))
            choose(tryIt)
            ready("Exit practice")
            ready(sample)
            assertEquals(previous, engine.phrase)
            fill("Your answer", sample)
            ui.waitUntil(5000) {
                ui.onAllNodesWithText("Exit practice").fetchSemanticsNodes().isEmpty()
            }
            assertEquals(previous, engine.phrase)
            choose(save)
            waitFor { engine.phrase == sample }
            ui.onNodeWithText(save).assertIsNotEnabled()
            assertEquals(alarms, engine.data.value.alarms.associate { it.id to it.fire })
        } finally {
            engine.prefs.edit().putString("phrase", previous).apply()
            engine.preview(testing)
        }
    }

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
        // Dismiss leads the page and is the default until another challenge is starred.
        assertEquals(Task.SIMPLE, original)
        ui.onNodeWithContentDescription("Practice Simple dismiss").assertIsDisplayed()
        ui.onNodeWithContentDescription("Default challenge, Simple dismiss").assertIsSelected()
        ui.onNodeWithContentDescription("Practice Phrase").assertIsDisplayed()
        ui.onNodeWithText("River@example.invalid", substring = true).assertDoesNotExist()
        shot("challenge-library")
        reveal(hasContentDescription("Practice Memory"))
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
        // The River event now uses Code + math. Only Forest has an answer to rehearse.
        reveal(hasText("No upcoming typing challenges on this calendar."))
        reveal(hasText("Alarmoment Forest hike"))
        ui.onNodeWithText("Alarmoment River hike").assertDoesNotExist()
        ui.onNodeWithText("Alarmoment Forest hike").assertHasClickAction()
        shot("calendar-phrases")
        reveal(hasText("Challenges"))
        tap("Challenges")
        ready("Silent practice")
        assertEquals(other, engine.defaultTask)
        makeDefault(original)
        assertEquals(before, schedule())
    }
}
