package app.bridgealarm

import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Test

/** Style presets in the bubble editor, with fictitious reminders only. */
class BubblePresetsTest : ToolFlow() {
    private fun card(preset: BubblePreset) =
        ui.onNodeWithContentDescription(preset.label() + ". " + preset.summary())

    private fun onlySelected(preset: BubblePreset?) {
        for (each in BubblePreset.entries) {
            val node = card(each).performScrollTo()
            if (each == preset) node.assertIsSelected() else node.assertIsNotSelected()
        }
    }

    private fun startReminder(create: String, add: String) {
        if (ui.onAllNodesWithText(create).fetchSemanticsNodes().isNotEmpty()) choose(create)
        else choose(add)
    }

    @Test
    fun presetsChangeOnlyTheLookAndCustomSurvivesRelaunch() {
        val store = ui.activity.bubbles
        val water = "Bring the water"
        try {
            openTool("Bubble reminder")
            skipGuide()
            startReminder("Create reminder", "Add reminder")
            fill("Reminder phrase", water)
            ui.onNode(hasSetTextAction() and hasText("Reminder phrase")).performImeAction()
            // A brand-new reminder starts as Soft pill, without the Custom badge.
            onlySelected(BubblePreset.SOFT_PILL)
            ui.onNodeWithText("Custom").assertDoesNotExist()
            // Placement is separate from the look: set it first, then check presets keep it.
            choose("Persistent bubble")
            ui.onNodeWithContentDescription("Top left").performScrollTo().performClick()
            ui.onNodeWithContentDescription("Top left").assertIsSelected()
            for (preset in
                listOf(
                    BubblePreset.HIGH_CONTRAST,
                    BubblePreset.PLAYFUL,
                    BubblePreset.SOFT_PILL,
                    BubblePreset.MINIMAL_CORNER,
                )) {
                card(preset).performScrollTo().performClick()
                onlySelected(preset)
                ui.onNodeWithText("Custom").assertDoesNotExist()
                card(preset).performScrollTo()
                shot("bubble-preset-" + preset.name.lowercase())
            }
            ui.onNodeWithText("Customize").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("Sunset · Small · Still").assertExists()
            // Changing any detail shows Custom and selects no preset.
            choose("Customize")
            choose("XL")
            ui.onNodeWithText("Custom").performScrollTo().assertIsDisplayed()
            onlySelected(null)
            ui.onNodeWithText("Custom").performScrollTo()
            shot("bubble-preset-custom")
            // Going back to the preset's size selects it again.
            choose("Small")
            onlySelected(BubblePreset.MINIMAL_CORNER)
            ui.onNodeWithText("Custom").assertDoesNotExist()
            choose("XL")
            ui.onNodeWithText("Custom").assertExists()
            tap("Save and enable")
            waitFor { store.reminders.value.any { it.rule.text == water } }
            val saved = store.reminders.value.single { it.rule.text == water }
            val expected =
                BubblePreset.MINIMAL_CORNER.applyTo(newBubbleRule())
                    .copy(
                        text = water,
                        size = BubbleSize.XL,
                        persistent = true,
                        dock = BubbleDock.TOP_LEFT,
                        enabled = true,
                    )
            assertEquals(expected, saved.rule)
            assertNull(BubblePreset.of(saved.rule))

            ui.activityRule.scenario.recreate()
            ready("Edit reminder")
            assertEquals(saved.rule, BubbleStore(ui.activity).current(saved.id)!!.rule)
            choose("Edit reminder")
            ready("Appearance")
            ui.onNodeWithText("Custom").performScrollTo().assertIsDisplayed()
            onlySelected(null)
            ui.onNodeWithText("Sunset · XL · Still").assertExists()
            ui.onNodeWithContentDescription("Cancel").performClick()
            ready("Edit reminder")
            assertEquals(saved.rule, store.current(saved.id)!!.rule)
        } finally {
            ui.runOnIdle {
                store.reminders.value.filter { it.rule.text == water }.forEach { store.delete(it.id) }
            }
        }
    }

    /** Every drawn copy of [text] wraps only between words. */
    private fun wholeWords(text: String) {
        val nodes = ui.onAllNodes(hasText(text), useUnmergedTree = true)
        val count = nodes.fetchSemanticsNodes().size
        assertTrue("$text is missing", count > 0)
        for (i in 0 until count) {
            val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            nodes[i].performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult,
            ) {
                it(results)
            }
            val layout = results.single()
            assertFalse(
                "$text breaks inside a word: " +
                    (0 until layout.lineCount).joinToString(" / ") {
                        text.substring(layout.getLineStart(it), layout.getLineEnd(it))
                    },
                layout.splitsAWord(text),
            )
        }
    }

    private fun visible(text: String) {
        val node = ui.onAllNodesWithText(text).filter(!hasSetTextAction())[0]
        // Fixed controls such as Save sit outside the scrolling area.
        runCatching { node.performScrollTo() }
        node.assertIsDisplayed()
        wholeWords(text)
    }

    /** Runs with the 200 % font and narrow screen block of the emulator check. */
    @Test
    fun spanishPresetsFitWithLargeType() {
        openTool("Bubble reminder")
        skipGuide()
        switchLocale("es")
        ready("Recordatorio flotante")
        val store = ui.activity.bubbles
        val water = "Toma agua"
        try {
            if (store.reminders.value.isEmpty()) {
                // The empty Bubbles tab: heading and buttons keep their words whole.
                for (text in
                    listOf(
                        "Recordatorio flotante",
                        "Repite una nota breve en pantalla",
                        "Crear recordatorio",
                        "Probar burbuja",
                    )) visible(text)
                ui.onNodeWithText("Crear recordatorio").performScrollTo()
                shot("bubbles-es-empty")
            }
            startReminder("Crear recordatorio", "Añadir recordatorio")
            fill("Frase de aviso", water)
            ui.onNode(hasSetTextAction() and hasText("Frase de aviso")).performImeAction()
            // With large text the title gets the whole row and Test becomes an icon.
            if (ui.activity.resources.configuration.fontScale > 1.3f)
                ui.onNodeWithContentDescription("Probar").assertIsDisplayed().assertHasClickAction()
            wholeWords("Recordatorio flotante")
            val width = ui.activity.resources.displayMetrics.widthPixels.toFloat()
            val target = with(ui.density) { 48.dp.toPx() }
            val lefts = mutableSetOf<Float>()
            for (preset in BubblePreset.entries) {
                val node = card(preset).performScrollTo().assertIsDisplayed()
                val bounds = node.fetchSemanticsNode().boundsInRoot
                assertTrue("${preset.label()} leaves the screen", bounds.right <= width + 1f)
                assertTrue("${preset.label()} is under 48 dp", bounds.height >= target)
                lefts += bounds.left
            }
            // At 200 % text on a narrow phone the cards stack in one column, so names such as
            // "Píldora suave" never break in the middle of a word.
            if (ui.activity.resources.configuration.fontScale >= 1.9f)
                assertEquals(1, lefts.size)
            card(BubblePreset.SOFT_PILL).assertIsSelected()
            card(BubblePreset.HIGH_CONTRAST).performScrollTo()
            shot("bubble-presets-es-large")
            card(BubblePreset.PLAYFUL).performScrollTo().performClick().assertIsSelected()
            choose("Personalizar")
            choose("Brillo")
            ui.onNodeWithText("Personalizado").performScrollTo().assertIsDisplayed()
            shot("bubble-presets-es-custom")
            for (text in
                listOf(
                    "Apariencia",
                    "Personalizado",
                    "Personalizar",
                    "Estilo",
                    "Opacidad",
                    "Opacidad del fondo",
                    "Opacidad del texto",
                    "Movimiento",
                    "Velocidad de animación",
                    "Burbuja persistente",
                    "Guardar y activar",
                )) visible(text)
            ui.onNodeWithText("Movimiento").performScrollTo()
            shot("bubble-editor-es-controls")
            tap("Guardar y activar")
            waitFor { store.reminders.value.any { it.rule.text == water } }
            val saved = store.reminders.value.single { it.rule.text == water }.rule
            assertEquals(BubblePreset.PLAYFUL.applyTo(saved).copy(effect = BubbleEffect.GLOW), saved)
            ready("Editar recordatorio")
            // The list of reminders: buttons keep their words whole too.
            for (text in
                listOf(
                    "Añadir recordatorio",
                    "Editar recordatorio",
                    "Mostrar recordatorios",
                    "Probar burbuja",
                )) visible(text)
            ui.onNodeWithText("Editar recordatorio").performScrollTo()
            shot("bubbles-es-list")
        } catch (failure: Throwable) {
            // Close an open editor so restoring the language cannot hide the real failure.
            runCatching {
                ui.onAllNodesWithContentDescription("Cancelar").fetchSemanticsNodes().let {
                    if (it.isNotEmpty()) ui.onNodeWithContentDescription("Cancelar").performClick()
                }
            }
            ui.runOnIdle {
                store.reminders.value.filter { it.rule.text == water }.forEach { store.delete(it.id) }
            }
            runCatching { switchLocale("") }
            throw failure
        }
        ui.runOnIdle {
            store.reminders.value.filter { it.rule.text == water }.forEach { store.delete(it.id) }
        }
        switchLocale("")
    }
}
