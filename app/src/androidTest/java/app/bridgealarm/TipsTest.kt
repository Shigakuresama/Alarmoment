package app.bridgealarm

import androidx.compose.ui.test.*
import org.junit.Test

/** The read-only Tips page: reachable from Settings and Calendars, in English and Spanish. */
class TipsTest : ToolFlow() {
    // A topic chip sits in the page's list, unlike a bottom tab with the same name.
    private fun chip(label: String) = hasText(label) and isSelectable() and hasAnyAncestor(hasScrollToIndexAction())

    @Test
    fun geminiCalendarTipOpensFromSettingsInEnglishAndSpanish() {
        openTool("Tips")
        reveal(hasText("Unmissable alarms with Gemini") and isHeading())
        ui.onNode(hasText("Unmissable alarms with Gemini") and isHeading()).assertIsDisplayed()
        reveal(hasText("Add ‘Alarmoment Pick up the cake’ tomorrow at 5 PM", substring = true))
        ui.onNodeWithText("Add ‘Alarmoment Pick up the cake’ tomorrow at 5 PM", substring = true)
            .assertIsDisplayed()
        reveal(hasText("open the Calendars tab", substring = true))
        ui.onNodeWithText("open the Calendars tab", substring = true).assertIsDisplayed()
        shot("tips-en")
        // A topic chip narrows the page to that topic; All brings every topic back.
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        val all = chip("All")
        val bubbles = chip("Bubble reminders")
        ui.onNode(all).assertIsSelected()
        ui.onNode(bubbles).assertIsNotSelected().performClick()
        waitFor { ui.onAllNodesWithText("Unmissable alarms with Gemini").fetchSemanticsNodes().isEmpty() }
        ui.onNode(bubbles).assertIsSelected()
        ui.onNode(hasText("Bubble reminders") and isHeading()).assertIsDisplayed()
        reveal(hasText("Gentle reminders on screen") and isHeading())
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        ui.onNode(all).performClick()
        ready("Unmissable alarms with Gemini")
        ui.onNode(all).assertIsSelected()
        reveal(hasText("Title prefixes"))
        reveal(hasText("Alarma Reto — works the same", substring = true))
        shot("tips-prefixes-en")
        try {
            switchLocale("es")
            ready("Alarmas que no se te escapan, con Gemini")
            ui.onNode(hasText("Alarmas que no se te escapan, con Gemini") and isHeading())
                .performScrollTo()
                .assertIsDisplayed()
            ui.onNodeWithText("Añade “Alarmoment Recoger el pastel” mañana", substring = true)
                .assertExists()
            ui.onNodeWithText("abre la pestaña Calendarios", substring = true).assertExists()
            shot("tips-es")
            // Every Spanish topic chip is there, with All still chosen.
            ui.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
            ui.onNode(chip("Todas")).assertIsSelected()
            for (topic in listOf("Calendarios y asistentes de voz", "Alarmas", "Recordatorios flotantes", "Amigos y tu teléfono"))
                ui.onNode(chip(topic)).assertExists()
            reveal(hasText("Prefijos del título"))
            reveal(hasText("Alarma Reto — funciona igual", substring = true))
        } finally {
            switchLocale("")
        }
        // The page stays open, possibly scrolled down. Its top shows the English title again.
        waitFor { ui.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().size == 1 }
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        ready("Unmissable alarms with Gemini")
        // A button to a Settings page keeps Tips as its Back destination.
        val library = hasText("Challenge library") and hasClickAction()
        reveal(library)
        ui.onNode(library).performClick()
        skipGuide()
        waitFor { ui.onAllNodesWithContentDescription("Back to Tips").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("Back to Tips").performClick()
        waitFor { ui.onAllNodesWithContentDescription("Back to settings").fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        ready("Unmissable alarms with Gemini")
        // The calendar tip's button jumps to the Calendars tab.
        reveal(hasText("Open Calendars"))
        tap("Open Calendars")
        ready("Categories")
        skipGuide()
        // The Calendars tab links back to the same tip.
        val link = hasText("Tip: create alarms by voice with Gemini")
        reveal(link)
        ui.onNode(link).performClick()
        ready("Unmissable alarms with Gemini")
        // Calendars → Tips → Back returns to Calendars.
        ui.onNodeWithContentDescription("Back to Calendars").performClick()
        // Calendars keeps its scroll position, so look for the link rather than the heading.
        waitFor { ui.onAllNodes(link).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Unmissable alarms with Gemini").assertDoesNotExist()
    }
}
