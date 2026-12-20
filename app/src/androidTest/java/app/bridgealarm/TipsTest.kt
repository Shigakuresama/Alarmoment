package app.bridgealarm

import androidx.compose.ui.test.*
import org.junit.Test

/** The read-only Tips page: reachable from Settings and Calendars, in English and Spanish. */
class TipsTest : ToolFlow() {
    @Test
    fun geminiCalendarTipOpensFromSettingsInEnglishAndSpanish() {
        openTool("Tips")
        ready("Unmissable alarms with Gemini")
        ui.onNode(hasText("Unmissable alarms with Gemini") and isHeading()).assertIsDisplayed()
        ui.onNodeWithText("Add ‘Alarmoment Pick up the cake’ tomorrow at 5 PM", substring = true)
            .assertIsDisplayed()
        ui.onNodeWithText("open the Calendars tab", substring = true).assertIsDisplayed()
        shot("tips-en")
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
