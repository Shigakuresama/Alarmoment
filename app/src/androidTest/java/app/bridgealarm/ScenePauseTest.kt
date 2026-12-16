package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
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
        val paused =
            ui.onNode(hasText("30", substring = true) and hasText("up to", substring = true))
        paused.assertExists()
        ui.onNodeWithText("Alarm active").assertDoesNotExist()
        Assert.assertEquals(original, control.getUnclippedBoundsInRoot())
        ui.runOnIdle { quiet.value = false }
        paused.assertDoesNotExist()
        ui.onNodeWithText("Alarm active").assertExists()
        Assert.assertEquals(original, control.getUnclippedBoundsInRoot())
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
