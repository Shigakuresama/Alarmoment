package app.bridgealarm

import android.Manifest
import android.content.Intent
import android.content.IntentFilter
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.test.platform.app.InstrumentationRegistry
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
    fun denyingCameraKeepsMathAvailableWithoutAnotherPrompt() {
        assertFalse(ui.activity.has(Manifest.permission.CAMERA))
        practice(Task.PHOTO)
        choose("Start camera")
        val access = InstrumentationRegistry.getInstrumentation().uiAutomation
        waitFor {
            val root = access.rootInActiveWindow ?: return@waitFor false
            val app = root.packageName?.toString() ?: return@waitFor false
            if (!app.endsWith(".permissioncontroller")) return@waitFor false
            root
                .findAccessibilityNodeInfosByText("allow")
                .firstOrNull {
                    it.isClickable &&
                        it.isVisibleToUser &&
                        it.isEnabled &&
                        it.text?.toString() in listOf("Don't allow", "Don’t allow")
                }
                ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
        ready("Camera access is off. You can finish with math.")
        ui.onNodeWithText("Start camera").assertDoesNotExist()
        ui.activityRule.scenario.recreate()
        ready("Camera access is off. You can finish with math.")
        shot("camera-denied")
        choose("Use math instead")
        ready("Your answer")
        assertFalse(ui.activity.has(Manifest.permission.CAMERA))
        ui.onNodeWithText("Check answer").assertExists()
        choose("Exit practice")
    }

    @Test
    fun qrHelpAndFallbackAreAvailable() {
        practice(Task.QR)
        ready("Start camera")
        choose("Start camera")
        ready("Center a QR code inside the camera view.")
        waitFor(18000) {
            ui.onAllNodes(
                    SemanticsMatcher.keyIsDefined(
                        androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo,
                    ),
                )
                .fetchSemanticsNodes()
                .isEmpty()
        }
        shot("qr-scanning")
        choose("Use math instead")
        ready("Check answer")
        choose("Exit practice")
    }

    // Optional extra pass with a QR fixture on the emulator's imagefile: camera.
    @Test
    fun scannedCodeFinishesWithoutOpeningItsContents() {
        val before = engine.data.value.alarms.map { it.id }.toSet()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        // A transient focus change does not tell us whether the QR opened a browser.
        // Watch for the actual web intent during the entire scan, including dismissal.
        val links =
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("https")
                addDataScheme("http")
            }
        val monitor = instrumentation.addMonitor(links, null, false)
        try {
            practice(Task.QR)
            choose("Start camera")
            ready("Challenge solved", 18000)
            awaitMainWindow(ui.activity)
            assertEquals(before, engine.data.value.alarms.map { it.id }.toSet())
            shot("qr-solved")
            assertEquals("Scanning must not open the QR link", 0, monitor.hits)
        } finally {
            instrumentation.removeMonitor(monitor)
        }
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
        if (ui.onAllNodesWithText("Turn on flashlight").fetchSemanticsNodes().isNotEmpty()) {
            choose("Turn on flashlight")
            val off = hasText("Turn off flashlight") and isEnabled()
            waitFor { ui.onAllNodes(off).fetchSemanticsNodes().isNotEmpty() }
            shot("photo-torch")
            ui.onNode(off).performScrollTo().performClick()
            val on = hasText("Turn on flashlight") and isEnabled()
            waitFor { ui.onAllNodes(on).fetchSemanticsNodes().isNotEmpty() }
        }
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
