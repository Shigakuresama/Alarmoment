package app.bridgealarm

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** The strict check-in's interval and response window, validated as the service will. */
class StrictCheckEditorTest {
    @get:Rule val ui = createComposeRule()

    private var draft = StrictCheckDraft()

    private fun show() {
        ui.setContent {
            var current by remember { mutableStateOf(StrictCheckDraft()) }
            BridgeTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    StrictCheckOptions(current) {
                        current = it
                        draft = it
                    }
                }
            }
        }
    }

    private fun chip(group: String, label: String) =
        hasAnyAncestor(hasTestTag(group)) and hasText(label) and hasClickAction()

    /** Override the app language for this process only, and put it back afterwards. */
    private fun <T> inLanguage(code: String, block: () -> T): T {
        val field = BridgeLanguage::class.java.getDeclaredField("active").apply { isAccessible = true }
        val saved = field.get(null)
        field.set(null, code)
        try {
            return block()
        } finally {
            field.set(null, saved)
        }
    }

    private fun check(
        strict: String,
        custom: String,
        hours: String,
        shorter: String,
        range: String,
    ) {
        show()
        ui.onNodeWithText(strict).performClick()
        ui.waitForIdle()
        assertTrue(draft.strict)
        // Presets: 30 min interval with a 15 min window is fine.
        ui.onNode(chip("strict-interval", "30 min")).performScrollTo().performClick()
        ui.onNode(chip("strict-window", "15 min")).performScrollTo().performClick()
        ui.waitForIdle()
        assertNull(draft.problem())
        assertEquals(30L, draft.intervalMinutes)
        assertEquals(15L, draft.windowMinutes)
        // A custom 45-minute window is not shorter than the 30-minute interval.
        ui.onNode(chip("strict-window", custom)).performScrollTo().performClick()
        ui.onNodeWithTag("strict-window-custom").performScrollTo().performTextInput("45")
        ui.waitForIdle()
        assertEquals(45L, draft.windowMinutes)
        ui.onNodeWithText(shorter).assertExists()
        // A custom interval of 2 hours fixes it.
        ui.onNode(chip("strict-interval", custom)).performScrollTo().performClick()
        ui.onNodeWithTag("strict-interval-custom").performScrollTo().performTextInput("2")
        ui.onNode(chip("strict-interval-unit", hours)).performScrollTo().performClick()
        ui.waitForIdle()
        assertEquals(120L, draft.intervalMinutes)
        assertNull(draft.problem())
        ui.onNodeWithText(shorter).assertDoesNotExist()
        // A window over an hour is out of range.
        ui.onNodeWithTag("strict-window-custom").performTextReplacement("61")
        ui.waitForIdle()
        ui.onNodeWithText(range).assertExists()
        assertNotNull(draft.problem())
    }

    @Test
    fun intervalAndWindowAreValidatedInEnglish() =
        inLanguage("en") {
            check(
                "Strict accountability",
                "Custom",
                "h",
                "The response window must be shorter than the check-in interval.",
                "Choose a response window from 1 to 60 minutes.",
            )
        }

    @Test
    fun intervalAndWindowAreValidatedInSpanish() =
        inLanguage("es") {
            check(
                "Responsabilidad estricta",
                "Personalizado",
                "h",
                "El margen de respuesta debe ser menor que el intervalo.",
                "Elige un margen de respuesta de 1 a 60 minutos.",
            )
        }
}
