package app.bridgealarm

import android.content.ClipboardManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.Assert.*
import org.junit.Test

internal fun PhoneFlow.fits(value: String, lines: Int, matcher: SemanticsMatcher = hasText(value)) {
    val results = mutableListOf<TextLayoutResult>()
    ui.onNode(matcher, useUnmergedTree = true).performSemanticsAction(
        SemanticsActions.GetTextLayoutResult,
    ) {
        it(results)
    }
    val text = results.single()
    // Compose may allocate a paragraph as wide as the parent while the label wraps its
    // content. Check each drawn line, including the final glyph, against the measured box.
    assertTrue("$value used too many lines", text.lineCount in 1..lines)
    assertEquals(value.length, text.getLineEnd(text.lineCount - 1))
    for (line in 0 until text.lineCount) {
        val right = text.getLineRight(line)
        val bottom = text.getLineBottom(line)
        assertFalse(text.isLineEllipsized(line))
        assertTrue(text.getLineLeft(line) >= -1f)
        assertTrue(
            "$value extends to $right x $bottom in ${text.size}",
            right <= text.size.width + 1f && bottom <= text.size.height + 1f,
        )
    }
}

internal fun PhoneFlow.switchLocale(code: String) {
    val before = ui.activity
    ui.runOnUiThread { AppLocale.apply(before, code) }
    // Like awaitMainWindow, allow for Android to restore focus. Check the new activity
    // through the platform without requesting a frame from the detached Compose window.
    val language = code.ifBlank { "device default" }
    ui.waitUntil("A new Alarmoment window has focus in $language", 20000L) {
        ui.runOnUiThread {
            ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(Stage.RESUMED)
                .filterIsInstance<MainActivity>()
                .any {
                    it !== before &&
                        it.hasWindowFocus() &&
                        it.window.decorView.isLaidOut &&
                        AppLocale.selected(it) == code
                }
        }
    }
}

class InterfaceTest : ToolFlow() {
    @Test
    fun spanishLayoutKeepsTheContactAndControlsReachable() {
        switchLocale("es")
        // Later classes on this phone read the English screens, even if this one fails.
        try {
            spanishLayout()
        } finally {
            switchLocale("")
        }
        ready("Developer")
        assertEquals("", AppLocale.selected(ui.activity))
    }

    private fun spanishLayout() {
        readyHome()
        if (ui.onAllNodesWithText("Omitir").fetchSemanticsNodes().isNotEmpty()) choose("Omitir")
        // The policy lives in Settings, so Home starts with the alarms.
        ui.onNodeWithText("Política de privacidad").assertDoesNotExist()
        ui.onNodeWithContentDescription("Añadir alarma").assertIsDisplayed()
        shot("spa-home")
        fits("Alarmoment", 1)
        for (label in listOf("Alarmas", "Burbujas", "Calendarios", "Grupos", "Ajustes"))
            fits(label, 1)
        ui.onNodeWithContentDescription("Practicar retos").assertIsDisplayed()
        ui.onNodeWithContentDescription("Asistente de alarmas").performClick()
        ready("Asistente de alarmas")
        ui.onNodeWithContentDescription("Volver a Alarmas").assertIsDisplayed()
        if (ui.onAllNodesWithText("Omitir").fetchSemanticsNodes().isNotEmpty()) choose("Omitir")
        shot("spa-more")
        tab("Ajustes")
        ready("Configurar alarmas")
        reveal(hasText("Información y privacidad"))
        tap("Información y privacidad")
        ui.waitForIdle()
        ui.waitUntil(7000) {
            ui.onAllNodesWithContentDescription("Volver a ajustes")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        if (ui.onAllNodesWithText("Omitir").fetchSemanticsNodes().isNotEmpty()) choose("Omitir")
        reveal(hasText("Desarrollador"))
        reveal(hasText("alarmomentapp@gmail.com"))
        ui.onNodeWithContentDescription("Copiar correo").assertIsDisplayed()
        shot("spa-author")
        reveal(hasText("Política de privacidad"))
        fits("Política de privacidad", 2)
    }

    @Test
    fun developerAddressCanBeCopiedAndPoliciesOpenOffline() {
        tab("Settings")
        ready("Alarm setup")
        skipGuide()
        reveal(hasText("About & privacy"))
        tap("About & privacy")
        ready("Developer")
        skipGuide()
        val email = "alarmomentapp@gmail.com"
        ui.onNodeWithText("Sergio Correa Martinengo").assertIsDisplayed()
        ui.onNodeWithText(email).assertIsDisplayed()
        shot("about-author")
        val copy = hasContentDescription("Copy email")
        ui.onNode(copy).performScrollTo().performClick()
        waitFor {
            ui.onAllNodesWithContentDescription("Email copied").fetchSemanticsNodes().isNotEmpty()
        }
        val clipboard = ui.activity.getSystemService(ClipboardManager::class.java)
        assertEquals(email, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        shot("about-contact")
        reveal(hasText("Privacy policy"))
        tap("Privacy policy")
        ready("Close")
        tap("Close")
        reveal(hasText("Group terms"))
        tap("Group terms")
        ready("Close")
        tap("Close")
        reveal(hasText("Font licenses"))
        tap("Font licenses")
        ready("Manrope")
        choose("Google Sans")
        ready("Close")
        tap("Close")
        ui.activityRule.scenario.recreate()
        ready("Developer")
        ui.onNodeWithContentDescription("Copy email").assertExists()
    }
}
