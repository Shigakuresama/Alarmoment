package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*

class ScenePauseTest {
    @get:Rule val ui = createComposeRule()
    private val pause = hasContentDescription("Pause background")
    private val resume = hasContentDescription("Resume background")

    @Before
    fun isolated() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("isolated") == "yes")
    }

    private fun show(task: Task, height: androidx.compose.runtime.State<Int>) {
        ui.setContent {
            BridgeTheme {
                Box(Modifier.fillMaxWidth().height(height.value.dp)) {
                    Challenge(task, "Hello", "07:30", scene = RingScene(AlarmFace.AURORA)) {}
                }
            }
        }
        ui.waitUntil(5000) { ui.onAllNodes(pause).fetchSemanticsNodes().size == 1 }
        ui.onNode(pause).assertIsDisplayed().performClick()
        ui.onNode(resume).assertIsDisplayed()
    }

    private fun remainsPaused() {
        ui.waitUntil(5000) { ui.onAllNodes(resume).fetchSemanticsNodes().size == 1 }
        ui.onNode(resume).performScrollTo().assertIsDisplayed().performClick()
        ui.onNode(pause).assertIsDisplayed()
    }

    @Test
    fun resumingSoundKeepsTheAnswerFieldInPlace() {
        verifyPauseBounds(Task.MATH, hasSetTextAction())
    }

    @Test
    fun resumingSoundKeepsTheMemoryCardsInPlace() {
        verifyPauseBounds(Task.MEMORY, hasContentDescription("Card 1 · Face down"))
    }

    @Test
    fun aWrappedSoundStatusPreservesTheAnswerFieldAtDoubleTextSize() {
        verifyPauseBounds(Task.MATH, hasSetTextAction(), large = true)
    }

    private fun verifyPauseBounds(task: Task, target: SemanticsMatcher, large: Boolean = false) {
        val quiet = mutableStateOf(false)
        ui.setContent {
            val normal = LocalDensity.current
            val density = if (large) Density(normal.density, 2f) else normal
            CompositionLocalProvider(LocalDensity provides density) {
                BridgeTheme {
                    Box(if (large) Modifier.width(320.dp) else Modifier.fillMaxWidth()) {
                        Challenge(
                            task,
                            "Hello",
                            "07:30",
                            count = 1,
                            quiet = quiet.value,
                            scene = RingScene(AlarmFace.HORIZON),
                        ) {}
                    }
                }
            }
        }
        val control = ui.onNode(target).performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Alarm active").assertExists()
        val original = control.getUnclippedBoundsInRoot()
        ui.runOnIdle { quiet.value = true }
        val paused = ui.onNodeWithText("Sound paused while answering")
        paused.assertExists()
        ui.onNodeWithText("Alarm active").assertDoesNotExist()
        Assert.assertEquals(original, control.getUnclippedBoundsInRoot())
        ui.runOnIdle { quiet.value = false }
        paused.assertDoesNotExist()
        ui.onNodeWithText("Alarm active").assertExists()
        Assert.assertEquals(original, control.getUnclippedBoundsInRoot())
    }

    @Test
    fun shortLandscapeKeepsThePromptAndSoundBesideTheAnswer() {
        val quiet = mutableStateOf(false)
        val scale = mutableFloatStateOf(1f)
        val phrase = "Mi agenda dice Mi alarma"
        ui.setContent {
            // The remaining space above the keyboard on a 2:1 phone in landscape.
            CompositionLocalProvider(LocalDensity provides Density(1f, scale.floatValue)) {
                BridgeTheme {
                    Box(
                        Modifier.requiredSize(
                                720.dp,
                                if (scale.floatValue == 1f) 132.dp else 150.dp,
                            )
                            .consumeWindowInsets(WindowInsets.safeDrawing)
                            .testTag("typing-area"),
                    ) {
                        Challenge(
                            Task.PHRASE,
                            phrase,
                            "10:44:21 AM",
                            count = 1,
                            quiet = quiet.value,
                            scene = RingScene(AlarmFace.HORIZON),
                        ) {}
                    }
                }
            }
        }
        val area = ui.onNodeWithTag("typing-area").fetchSemanticsNode().boundsInRoot
        val field = ui.onNode(hasSetTextAction()).assertIsDisplayed()
        val position = field.fetchSemanticsNode().boundsInRoot
        val submit =
            ui.onNodeWithContentDescription(tr("Stop alarm", "Detener alarma"))
                .assertIsDisplayed()
                .assertHasClickAction()
        val button = submit.fetchSemanticsNode().boundsInRoot
        Assert.assertTrue(button.left >= position.left && button.right <= position.right)
        val prompt =
            ui.onNodeWithText(tr("Type this phrase exactly", "Escribe esta frase tal cual"))
                .assertIsDisplayed()
        val question = ui.onNodeWithText(phrase).assertIsDisplayed()
        Assert.assertTrue(
            "The task belongs beside the input",
            prompt.fetchSemanticsNode().boundsInRoot.right <= position.left,
        )
        Assert.assertTrue(question.fetchSemanticsNode().boundsInRoot.right <= position.left)
        Assert.assertTrue(
            position.height >= 52f && position.bottom < area.bottom && position.top >= area.top,
        )
        ui.onNodeWithText(tr("Alarm active", "Alarma activa")).assertIsDisplayed()
        ui.runOnIdle { quiet.value = true }
        val status =
            ui.onNodeWithText(tr("Sound paused while answering", "Sonido en pausa durante el reto"))
                .assertIsDisplayed()
        val statusBounds = status.fetchSemanticsNode().boundsInRoot
        Assert.assertTrue(statusBounds.left >= position.left && statusBounds.bottom <= position.top)
        Assert.assertEquals(position, field.fetchSemanticsNode().boundsInRoot)

        field.performTextReplacement("Mi agenda")
        ui.runOnIdle { scale.floatValue = 2f }
        field.assertTextContains("Mi agenda")
        val shortStatus = ui.onNodeWithText(tr("Sound paused", "Sonido en pausa"))
        val shortPrompt = ui.onNodeWithText(tr("Copy the phrase", "Copia la frase"))
        for (control in listOf(question, field, shortStatus, submit, shortPrompt)) {
            val node = control.assertIsDisplayed().fetchSemanticsNode()
            Assert.assertTrue(
                "Clipped at double text size: ${node.boundsInRoot} of ${node.size} (${node.config.getOrElse(SemanticsProperties.Text) { emptyList() }})",
                node.boundsInRoot.height + 1f >= node.size.height,
            )
        }
    }

    @Test
    fun shortWindowsAlwaysOfferPause() {
        val height = mutableIntStateOf(320)
        show(Task.MATH, height)
        ui.runOnIdle { height.intValue = 460 }
        remainsPaused()
    }

    @Test
    fun switchingToMathKeepsAnExplicitPause() {
        show(Task.MEMORY, mutableIntStateOf(670))
        ui.onNodeWithText("Use math instead").performScrollTo().performClick()
        ui.onNodeWithText("Solve the calculation").assertExists()
        remainsPaused()
    }

    @Test
    fun completingTheCodeKeepsAnExplicitPause() {
        show(Task.COMBO, mutableIntStateOf(670))
        ui.onNodeWithText("Step 1 / 2").assertExists()
        val code = Regex("[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{6}")
        val visible =
            ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
                .fetchSemanticsNodes()
                .flatMap { it.config[SemanticsProperties.Text] }
                .single { code.matches(it.text) }
        ui.onNode(hasSetTextAction()).performScrollTo().performTextReplacement(visible.text)
        ui.onNodeWithText("Step 2 / 2").assertExists()
        remainsPaused()
    }
}
