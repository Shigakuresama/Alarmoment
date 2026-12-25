package app.bridgealarm

import android.content.ClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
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

/** A link or a code has no spaces, so its lines can end anywhere. */
private val CODE = Regex("""(?=\S*[\d/@_])\S{14,}""")

/** Texts on the screen with a line that ends inside a word, as the lines a person sees. */
internal fun PhoneFlow.brokenWords(only: SemanticsMatcher = SemanticsMatcher("any text") { true }) =
    ui.onAllNodes(
            only and
                SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult) and
                SemanticsMatcher.keyNotDefined(SemanticsProperties.EditableText),
            useUnmergedTree = true,
        )
        .fetchSemanticsNodes()
        .mapNotNull { node ->
            val results = mutableListOf<TextLayoutResult>()
            ui.runOnUiThread {
                node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
            }
            val layout = results.singleOrNull() ?: return@mapNotNull null
            val text = layout.layoutInput.text.text
            if (!layout.splitsAWord(text) || CODE.containsMatchIn(text)) null
            else
                (0 until layout.lineCount).joinToString(" / ") {
                    text.substring(layout.getLineStart(it), layout.getLineEnd(it)).trim()
                }
        }

/** Every drawn copy of [text] wraps only between words. */
internal fun PhoneFlow.wholeWords(text: String) {
    ui.onAllNodes(hasText(text), useUnmergedTree = true).onFirst().assertExists()
    assertEquals(emptyList<String>(), brokenWords(hasText(text)))
}

/** Changes the app's language, by default without touching the screen, and waits for the new one. */
internal fun PhoneFlow.switchLocale(
    code: String,
    change: () -> Unit = { ui.runOnUiThread { AppLocale.apply(ui.activity, code) } },
) {
    val before = ui.activity
    change()
    awaitNewScreen("A new Alarmoment window in ${code.ifBlank { "the phone's language" }}") {
        it !== before && AppLocale.selected(it) == code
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
        // It was opened from Alarms, so that tab stays selected.
        val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        ui.onNode(tab and hasText("Alarmas")).assertIsSelected()
        ui.onNode(tab and hasText("Ajustes")).assertIsNotSelected()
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
