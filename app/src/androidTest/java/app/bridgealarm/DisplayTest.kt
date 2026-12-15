package app.bridgealarm

import android.content.res.Configuration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

/** Uses system app locales, night mode and text scaling on the isolated profile. */
class DisplayTest : PhoneFlow() {
    private fun labels() {
        for (label in listOf("Alarmas", "Calendarios", "Grupos", "Ajustes")) ui.onNode(
                hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab),
            )
            .assertIsDisplayed()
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
        labels()
        ui.onNodeWithContentDescription("Añadir alarma").assertIsDisplayed()
        shot("es-home")
        tab("Calendarios")
        labels()
        ui.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasContentDescription("Añadir categoría"))
        shot("es-calendars")
        ui.onNodeWithContentDescription("Añadir categoría").performScrollTo().performClick()
        shot("es-category")
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
            .sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        ui.waitForIdle()
        tab("Grupos")
        labels()
        ready("Cómo conectarse")
        shot("es-groups")
        tab("Ajustes")
        labels()
        ready("Configurar alarmas")
        shot("es-settings")
        choose("Configurar alarmas")
        choose("Abrir la guía")
        ready("Ahora no")
        ui.onNodeWithText("Configurar alarmas").assertIsDisplayed()
        ui.onNodeWithText("Ahora no").assertIsDisplayed()
        shot("es-welcome")
        choose("Configurar alarmas")
        ready("Tu configuración")
        shot("es-summary")
        choose("Volver a ajustes")
        ready("Abrir la guía")
    }
}
