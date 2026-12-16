package app.bridgealarm

import android.Manifest
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

/** The emulator supplies a synthetic camera. Nothing should be added to the photo library. */
class CameraPracticeTest : ToolFlow() {
    private fun practice(task: Task) {
        openTool("Challenge library")
        skipGuide()
        val button = hasContentDescription("Practice " + task.label())
        reveal(button)
        shot("library-" + task.name.lowercase())
        ui.onNode(button).performClick()
        ready("Use math instead")
    }

    @Test
    fun photoCanSwitchToMathWithoutCameraAccess() {
        assertFalse(ui.activity.has(Manifest.permission.CAMERA))
        practice(Task.PHOTO)
        ready("Start camera")
        shot("camera-opt-in")
        choose("Use math instead")
        ready("Check answer")
        assertFalse(ui.activity.has(Manifest.permission.CAMERA))
        shot("math-alternative")
        choose("Exit practice")
        reveal(hasContentDescription("Practice Photo"))
    }

    @Test
    fun qrHelpAndFallbackAreAvailable() {
        practice(Task.QR)
        ready("Start camera")
        choose("Start camera")
        ready("Center a QR code inside the camera view.")
        shot("qr-scanning")
        choose("Use math instead")
        ready("Check answer")
        choose("Exit practice")
    }

    // Optional extra pass with a QR fixture on the emulator's imagefile: camera.
    @Test
    fun scannedCodeFinishesWithoutOpeningItsContents() {
        val before = engine.data.value.alarms.map { it.id }.toSet()
        practice(Task.QR)
        choose("Start camera")
        ready("Challenge solved", 18000)
        assertEquals(before, engine.data.value.alarms.map { it.id }.toSet())
        assertTrue(ui.activity.hasWindowFocus())
        shot("qr-solved")
    }

    @Test
    fun shutterEndsPractice() {
        assertTrue(ui.activity.has(Manifest.permission.CAMERA))
        val before = engine.data.value.alarms.map { it.id }.toSet()
        practice(Task.PHOTO)
        choose("Start camera")
        val enabled = hasText("Take photo") and isEnabled()
        waitFor(18000) { ui.onAllNodes(enabled).fetchSemanticsNodes().isNotEmpty() }
        shot("photo-shutter")
        ui.onNode(enabled).performScrollTo().performClick()
        ready("Challenge solved", 15000)
        assertEquals(before, engine.data.value.alarms.map { it.id }.toSet())
    }

    @Test
    fun practiceGuideActionsAreReadableOnAlarmBackground() {
        engine.prefs.edit().remove(Task.MEMORY.lesson().key).apply()
        practice(Task.MEMORY)
        ready("Quick guide  ·  1 / 2")
        ui.onNodeWithText("Skip").performScrollTo()
        ui.waitForIdle()
        shot("memory-guide")
        // A semantics label alone can still be printed in the same color as its surface.
        for (action in listOf("Skip", "Next")) {
            val pixels = ui.onNodeWithText(action).captureToImage().toPixelMap()
            var light = 0f
            var dark = 1f
            for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
                val l = pixels[x, y].luminance()
                light = maxOf(light, l)
                dark = minOf(dark, l)
            }
            val contrast = (light + 0.05f) / (dark + 0.05f)
            assertTrue("$action contrast was $contrast", contrast >= 4.5f)
        }
        choose("Next")
        ready("Got it")
        choose("Back")
        ready("Next")
        choose("Skip")
        ui.onNodeWithText("Skip").assertDoesNotExist()
        ready("Match the pairs")
    }

    @Test
    fun matchingCardsStayRevealedOnRotation() {
        practice(Task.MEMORY)
        ready("Match the pairs")
        val down = hasContentDescription("Card 1 · Face down")
        ui.onNode(down).performScrollTo().performClick()
        val turned = hasContentDescription("Card 1 ·", substring = true) and !down
        ui.onNode(turned).assertExists()
        ui.activityRule.scenario.recreate()
        ready("Match the pairs")
        ui.onNode(turned).assertExists()
        ui.onNodeWithContentDescription("Card 2 · Face down").performClick()
        ui.mainClock.advanceTimeBy(300)
        shot("memory-pairs")
        choose("Use math instead")
        ready("Check answer")
    }
}
