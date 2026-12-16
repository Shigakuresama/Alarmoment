package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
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
