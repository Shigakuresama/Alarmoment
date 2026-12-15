package app.bridgealarm

import android.content.res.Configuration
import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

/** Uses the system locale, night mode, and text scaling on the isolated device. */
class DisplayTest : PhoneFlow() {
    @Test
    fun spanishDarkAndLargeType() {
        val current = ui.activity.resources.configuration
        assertEquals("es", current.locales[0].language)
        assertTrue(current.fontScale >= 1.9f)
        assertEquals(
            Configuration.UI_MODE_NIGHT_YES,
            current.uiMode and Configuration.UI_MODE_NIGHT_MASK,
        )
        ui.onNodeWithContentDescription("Añadir alarma").assertIsDisplayed()
        shot("es-home")
        tab("Calendarios")
        ready("Categorías")
        shot("es-calendars")
        ui.onNodeWithContentDescription("Añadir categoría").performClick()
        shot("es-category")
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
            .sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        ui.waitForIdle()
        tab("Grupos")
        ready("Nuevo grupo")
        shot("es-groups")
        choose("Nuevo grupo")
        shot("es-invite")
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
            .sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        ui.waitForIdle()
        tab("Ajustes")
        ready("Recordatorio flotante")
        shot("es-settings")
    }
}
