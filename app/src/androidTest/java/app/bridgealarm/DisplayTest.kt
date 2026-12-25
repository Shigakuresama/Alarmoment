package app.bridgealarm

import android.content.res.Configuration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Test

/** Uses system app locales, night mode and text scaling on the isolated profile. */
class DisplayTest : PhoneFlow() {
    private fun labels() {
        for (label in listOf("Alarmas", "Burbujas", "Calendarios", "Grupos", "Ajustes")) ui.onNode(
                hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab),
            )
            .assertIsDisplayed()
    }

    // At 200% even the introduction can fill the viewport. Scroll to the
    // requested action and check the rendered control, including below the fold.
    private fun reach(text: String) {
        ui.waitForIdle()
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text))
        ui.onNodeWithText(text).performScrollTo().assertIsDisplayed()
    }

    /** Two rows of buttons follow each other and end inside the window, whatever their labels need. */
    private fun buttonsStandApart(vararg labels: String) {
        val window = ui.onNode(isDialog()).getUnclippedBoundsInRoot()
        val buttons =
            labels.map {
                ui.onNode(hasText(it) and hasClickAction() and hasAnyAncestor(isDialog()))
                    .getUnclippedBoundsInRoot()
            }
        for ((above, below) in buttons.zipWithNext())
            assertTrue("$above, then $below", below.top - above.bottom in 0.dp..16.dp)
        assertTrue("${buttons.last()} in $window", buttons.last().bottom <= window.bottom - 16.dp)
    }

    @Test
    fun spanishDarkAndLargeType() {
        val current = ui.activity.resources.configuration
        assertEquals("es", current.locales[0].language)
        assertTrue(current.fontScale >= 1.9f)
        assertEquals(
            Configuration.UI_MODE_NIGHT_YES,
            current.uiMode and Configuration.UI_MODE_NIGHT_MASK,
        )
        // Standalone CI shard starts from a cleared app; dismiss the Spanish welcome guide if shown.
        ui.waitUntil(10000) {
            ui.onAllNodesWithText("Ahora no").fetchSemanticsNodes().isNotEmpty() ||
                ui.onAllNodesWithContentDescription("Añadir alarma").fetchSemanticsNodes().isNotEmpty()
        }
        if (ui.onAllNodesWithText("Ahora no").fetchSemanticsNodes().isNotEmpty()) choose("Ahora no")
        labels()
        ui.onNodeWithContentDescription("Añadir alarma").assertIsDisplayed()
        shot("es-home")
        fits("Alarmoment", 1)
        ui.onNodeWithText("Política de privacidad").assertDoesNotExist()
        // Five tabs at 200%: every label stays on one line and nothing is clipped.
        for (label in listOf("Alarmas", "Burbujas", "Calendarios", "Grupos", "Ajustes"))
            fits(label, 1)
        ui.onNodeWithContentDescription("Practicar retos").assertIsDisplayed()
        ui.onNodeWithContentDescription("Asistente de alarmas").assertIsDisplayed()
        tab("Burbujas")
        labels()
        reach("Crear recordatorio")
        shot("es-bubbles")
        tab("Calendarios")
        labels()
        ui.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText("Crear una categoría"))
        shot("es-calendars")
        ui.onNodeWithText("Crear una categoría").performScrollTo().performClick()
        shot("es-category")
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
            .sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        ui.waitForIdle()
        tab("Grupos")
        labels()
        reach("Cómo conectarse")
        tap("Cómo conectarse")
        val firstStep = "1. Abre Grupos en cada teléfono. Inicia sesión o crea una cuenta."
        ready(firstStep)
        ui.onNodeWithText(firstStep).performScrollTo().assertIsDisplayed()
        shot("es-groups")
        tab("Ajustes")
        labels()
        reach("Configurar alarmas")
        shot("es-settings")
        // No title on the page is cut inside a word. The list ends where the next tap is.
        val pages =
            listOf(
                Destination.SOUNDS,
                Destination.FACE,
                Destination.CHALLENGES,
                Destination.ASSISTANT,
                Destination.BACKUP,
                Destination.TIPS,
                Destination.GUIDES,
                Destination.ABOUT,
            )
        val sections =
            listOf("Al sonar y retos", "Asistente y copia", "Preferencias", "Ayuda y legal")
        for (title in sections + pages.map { it.label } + "Configurar alarmas") {
            reach(title)
            wholeWords(title)
        }
        choose("Configurar alarmas")
        reach("Abrir sobre otras apps")
        choose("Abrir sobre otras apps")
        // Here the second label takes two lines.
        buttonsStandApart("Abrir ajustes", "Mantener desactivado")
        shot("es-window")
        ui.onNodeWithText("Mantener desactivado").performClick()
        // Five stacked tabs take three rows at 200%; the guide button starts below the fold.
        reach("Abrir la guía")
        choose("Abrir la guía")
        ready("Ahora no")
        ui.onNodeWithText("Configurar alarmas").assertIsDisplayed()
        ui.onNodeWithText("Ahora no").assertIsDisplayed()
        shot("es-welcome")
        ui.onNodeWithText("Prueba un aviso silencioso").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Configurar alarmas").assertIsDisplayed()
        shot("es-welcome-end")
        fits("Política de privacidad", 2)
        fits("Ahora no", 1)
        choose("Configurar alarmas")
        ready("Sobre tus otras apps")
        shot("es-over-apps")
        choose("Continuar")
        ready("Tu configuración")
        shot("es-summary")
        choose("Volver a ajustes")
        ready("Abrir la guía")
    }
}
