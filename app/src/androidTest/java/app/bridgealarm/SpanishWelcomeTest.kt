package app.bridgealarm

import android.Manifest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

/** Fresh Spanish-language profile on the test phone. No permission prompt is needed. */
class SpanishWelcomeTest : PhoneFlow() {
    @Test
    fun skipTheIntroductionAndCreateASilentReminder() {
        ready("Ahora no")
        ui.onNodeWithText("Alarmas que siguen tus planes").assertIsDisplayed()
        ui.onNodeWithText("Despierta con un reto").assertExists()
        ui.onNodeWithText("Prueba un aviso silencioso").assertExists()
        shot("welcome-es")
        choose("Ahora no")
        ready("Herramientas")
        assertFalse(ui.activity.has(Manifest.permission.READ_CALENDAR))
        assertFalse(ui.activity.has(Manifest.permission.POST_NOTIFICATIONS))
        tap("Herramientas")
        ready("Asistente de alarmas")
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Recordatorio flotante"))
        choose("Recordatorio flotante")
        ready("Omitir")
        choose("Omitir")
        choose("Crear recordatorio")
        fill("Frase de aviso", "Toma agua")
        ui.onNodeWithContentDescription("Opacidad del texto")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(65f) }
        ui.onNodeWithContentDescription("Velocidad de animación")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(150f) }
        ui.onNodeWithText("1,5×", substring = true).assertIsDisplayed()
        shot("bubble-controls-es")
        tap("Probar")
        ready("Vista previa")
        shot("bubble-preview-es")
        tap("Listo")
        ready("Guardar y activar")
        tap("Guardar y activar")
        val store = ui.activity.bubbles
        waitFor { store.reminders.value.size == 1 }
        val reminder = store.reminders.value.single()
        assertEquals(150, reminder.rule.speedPercent)
        assertEquals(65, reminder.rule.textOpacity)
        assertEquals(85, reminder.rule.opacity)
        assertEquals(30, reminder.rule.minimum)
        assertEquals(60, reminder.rule.maximum)
        ui.runOnIdle { store.delete(reminder.id) }
    }
}
