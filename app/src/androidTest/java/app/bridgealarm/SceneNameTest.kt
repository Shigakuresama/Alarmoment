package app.bridgealarm

import android.graphics.Color
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*

/** Where the alarm's name goes on the alarm screen. */
class SceneNameTest {
    @get:Rule val ui = createComposeRule()
    private val time = "07:30"
    private val long = "Reunión con la maestra de Lucía en la escuela primaria del barrio"

    @Before
    fun isolated() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("isolated") == "yes")
    }

    private fun lines(text: String): TextLayoutResult {
        val found = mutableListOf<TextLayoutResult>()
        ui.onNodeWithText(text).performSemanticsAction(
            SemanticsActions.GetTextLayoutResult,
        ) {
            it(found)
        }
        return found.single()
    }

    /** How much the white letters stand out from what is right beside them. A tenth may do worse. */
    private fun contrast(image: ImageBitmap): Float {
        val pixels = image.toPixelMap()
        val reach = 5
        val edges = mutableListOf<Float>()
        for (y in 0 until pixels.height step 3) for (x in reach until pixels.width) {
            if (pixels[x, y].luminance() < .9f || pixels[x - 1, y].luminance() >= .9f) continue
            edges += 1.05f / ((1..reach).minOf { pixels[x - it, y].luminance() } + .05f)
        }
        return edges.sorted()[edges.size / 10]
    }

    /** The room between the bars of a small phone, 360 × 640 dp with three buttons. */
    @Test
    fun aLongNameLeavesTheTimeAndStopOnEveryBackground() {
        val face = mutableStateOf(AlarmFace.HORIZON)
        val scale = mutableFloatStateOf(1f)
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = app.engine().options
        // The hardest photo to read on. Android 9 has no photo library to add it from.
        val white = "white"
        if (Build.VERSION.SDK_INT >= 29) check(importTestImage(app, white, Color.WHITE))
        val photo = settings.mediaId(white)
        ui.setContent {
            val normal = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(normal.density, scale.floatValue),
            ) {
                BridgeTheme {
                    Box(
                        Modifier.requiredSize(360.dp, 568.dp)
                            .consumeWindowInsets(WindowInsets.safeDrawing)
                            .testTag("phone"),
                    ) {
                        Challenge(
                            Task.SIMPLE,
                            "",
                            time,
                            count = 1,
                            scene = RingScene(face.value, mediaId = photo),
                            name = long,
                        ) {}
                    }
                }
            }
        }
        val seen = mutableMapOf<String, Float>()
        try {
            for (size in listOf(1f, 2f)) for (each in AlarmFace.entries) {
                ui.runOnIdle {
                    scale.floatValue = size
                    face.value = each
                }
                // A photo takes a moment to load.
                if (each == AlarmFace.PHOTO && photo.isNotEmpty())
                    ui.waitUntil(5000) {
                        val phone = ui.onNodeWithTag("phone").captureToImage().toPixelMap()
                        phone[phone.width / 40, phone.height / 2].luminance() > .5f
                    }
                fits(each, size)
                if (each.fullImage)
                    seen["$each at $size"] =
                        contrast(ui.onNodeWithText(long).captureToImage())
            }
            Assert.assertTrue("Contrast of the name: $seen", seen.values.all { it >= 3f })
        } finally {
            if (photo.isNotEmpty()) PersonalScene.delete(app, photo)
        }
    }

    private fun fits(each: AlarmFace, size: Float) {
        val phone = ui.onNodeWithTag("phone").getUnclippedBoundsInRoot()
        val clock = ui.onNodeWithText(time).assertIsDisplayed().getUnclippedBoundsInRoot()
        val name = ui.onNodeWithText(long).assertIsDisplayed().getUnclippedBoundsInRoot()
        val button =
            ui.onNodeWithText("Hold · Stop").assertIsDisplayed().getUnclippedBoundsInRoot()
        val where = "$each at $size: time $clock, name $name, stop $button, phone $phone"
        Assert.assertTrue(where, clock.bottom <= name.top + 1.dp)
        Assert.assertTrue(where, name.bottom <= button.top)
        Assert.assertTrue(where, button.bottom <= phone.bottom)
        val text = lines(long)
        Assert.assertTrue(where, text.lineCount <= 2)
        Assert.assertFalse("$where breaks a word", text.splitsAWord(long))
        captureScreen("name-${each.name.lowercase()}" + if (size > 1f) "-large" else "")
    }

    @Test
    fun aPhraseThatIsTheNameIsNotSaidTwice() {
        val phrase = mutableStateOf("Morning walk")
        ui.setContent {
            BridgeTheme {
                Challenge(Task.PHRASE, phrase.value, time, count = 1, name = "Morning walk") {}
            }
        }
        ui.onAllNodesWithText("Morning walk").assertCountEquals(1)
        ui.runOnIdle { phrase.value = "I am ready" }
        ui.onNodeWithText("I am ready").assertExists()
        ui.onNodeWithText("Morning walk").assertIsDisplayed()
    }
}
