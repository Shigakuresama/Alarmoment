package app.bridgealarm

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class BubbleMotionTest {
    @get:Rule val ui = createComposeRule()

    @Before
    fun onlyInIsolatedTests() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("isolated") == "yes")
    }

    @Test
    fun liveAndPreviewCrossTheSameFractionAtEachSpeed() {
        // Both sizes use their own travel distance. Compare fractions rather than pixels.
        val labels = listOf("A", "B", "C", "D")
        ui.mainClock.autoAdvance = false
        ui.setContent {
            BridgeTheme {
                Column(Modifier.fillMaxSize()) {
                    for (preview in listOf(false, true)) {
                        Row(Modifier.fillMaxWidth().weight(1f)) {
                            for ((column, speed) in listOf(50, 200).withIndex()) {
                                Box(Modifier.fillMaxHeight().weight(1f)) {
                                    val rule =
                                        BubbleRule(
                                            text = labels[(if (preview) 2 else 0) + column],
                                            direction = BubbleDirection.DOWN,
                                            speedPercent = speed,
                                        )
                                    DriftingBubble(rule, sample = preview, pause = {}, done = {})
                                }
                            }
                        }
                    }
                }
            }
        }
        fun positions() = labels.map {
            ui.onNodeWithText(it).fetchSemanticsNode().boundsInRoot.center.y
        }
        ui.mainClock.advanceTimeBy(32)
        val start = positions()
        ui.mainClock.advanceTimeBy(2250)
        val middle = positions()
        ui.mainClock.advanceTimeBy(2400)
        val fastFinish = positions()
        ui.mainClock.advanceTimeBy(14000)
        val end = positions()
        for (i in labels.indices) {
            val distance = end[i] - start[i]
            assertTrue("Card ${labels[i]} did not move", distance > 30f)
            val fast = i % 2 == 1
            assertEquals(if (fast) .50f else .125f, (middle[i] - start[i]) / distance, .03f)
            assertEquals(if (fast) 1f else .26f, (fastFinish[i] - start[i]) / distance, .03f)
        }
    }

    @Test
    fun textOpacityFadesOutlineAndLettersTogether() {
        val opacity = mutableIntStateOf(100)
        ui.setContent {
            BridgeTheme {
                Box(
                    Modifier.size(180.dp, 72.dp).testTag("ink").background(Color.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    BubbleText(
                        BubbleRule(
                            text = "Alarm",
                            opacity = 25,
                            textOpacity = opacity.intValue,
                            effect = BubbleEffect.GLOW,
                            size = BubbleSize.XL,
                        ),
                        0f,
                    )
                }
            }
        }
        fun light(): Float {
            val image = ui.onNodeWithTag("ink").captureToImage().toPixelMap()
            var strongest = 0f
            for (y in 0 until image.height step 2) for (x in 0 until image.width step 2) {
                strongest = maxOf(strongest, image[x, y].red)
            }
            return strongest
        }
        val bright = light()
        ui.runOnIdle { opacity.intValue = 70 }
        val dim = light()
        // Older reminders saved below the 70 % floor are drawn at the floor.
        ui.runOnIdle { opacity.intValue = 30 }
        val floored = light()
        assertTrue("Opaque letters must be legible", bright > .9f)
        assertEquals(.7f, dim / bright, .065f)
        assertEquals(dim, floored, .02f)
    }
}

/** The lab disables Android animations before launching this activity. */
class ReducedBubbleTest {
    @get:Rule val ui = createComposeRule()

    @Test
    fun reducedMotionKeepsTheReminderVisibleWithoutDriftingOrPulsing() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("isolated") == "yes")
        assertFalse(android.animation.ValueAnimator.areAnimatorsEnabled())
        ui.mainClock.autoAdvance = false
        ui.setContent {
            BridgeTheme {
                Box(Modifier.fillMaxSize().testTag("screen")) {
                    DriftingBubble(
                        BubbleRule(
                            text = "Stretch",
                            speedPercent = 200,
                            effect = BubbleEffect.PULSE,
                            color = BubbleColor.AURORA,
                            direction = BubbleDirection.DOWN,
                        ),
                        sample = false,
                        pause = {},
                        done = {},
                    )
                }
            }
        }
        ui.mainClock.advanceTimeBy(32)
        val node = ui.onNodeWithText("Stretch").assertIsDisplayed()
        val before = node.fetchSemanticsNode().boundsInRoot
        val first = node.captureToImage().toPixelMap()
        val center = ui.onNodeWithTag("screen").fetchSemanticsNode().boundsInRoot.center
        assertEquals(center.y, before.center.y, 120f)
        ui.mainClock.advanceTimeBy(1500)
        assertEquals(before, node.assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
        val later = node.captureToImage().toPixelMap()
        for (y in 0 until first.height step 5) for (x in 0 until first.width step 5) {
            assertEquals(first[x, y], later[x, y])
        }
    }
}
