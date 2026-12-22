package app.bridgealarm

import androidx.compose.ui.test.*
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

/** Sample the illustration between the clock and the card, independent of the navigation bar. */
internal fun landscapePixels(): IntArray {
    val device = InstrumentationRegistry.getInstrumentation().uiAutomation
    val frame = checkNotNull(device.takeScreenshot())
    try {
        return IntArray(80 * 36) { cell ->
            val x = (cell % 80 + 1) * frame.width / 82
            val y = (220 + (cell / 80) * 8) * frame.height / 1000
            frame.getPixel(x, y)
        }
    } finally {
        frame.recycle()
    }
}

/** One change can be the picture loading or the screen opening. A moving scene keeps changing. */
internal fun expectMovement(waitFor: (condition: () -> Boolean) -> Unit) =
    repeat(3) {
        val first = landscapePixels()
        waitFor {
            val later = landscapePixels()
            first.indices.count { first[it] != later[it] } > 28
        }
    }

internal fun ToolFlow.expectMovement() = expectMovement { waitFor(5200, it) }

internal fun ToolFlow.expectStill() {
    ui.waitForIdle()
    Thread.sleep(400) // Let the last compositor frame and the button ripple settle.
    val first = landscapePixels()
    Thread.sleep(620)
    val later = landscapePixels()
    val changes = first.indices.count { first[it] != later[it] }
    assertTrue("Still background changed $changes samples", changes < 4)
}

internal fun ToolFlow.backgroundButton(name: String) {
    val target = hasContentDescription(name)
    waitFor { ui.onAllNodes(target).fetchSemanticsNodes().size == 1 }
    ui.onNode(target).assertIsDisplayed().performClick()
}

class AnimatedSceneTest : ToolFlow() {
    @Test
    fun androidRemoveAnimationsPausesAnOpenScene() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        fun shell(command: String) =
            android.os.ParcelFileDescriptor.AutoCloseInputStream(
                    instrumentation.uiAutomation.executeShellCommand(command),
                )
                .bufferedReader()
                .use { it.readText().trim() }
        check(
            shell("getprop ro.kernel.qemu") == "1" &&
                shell("dumpsys account").contains("Accounts: 0") &&
                ui.activity.packageName == "app.bridgealarm.dev",
        )
        val before = shell("settings get global animator_duration_scale")
        check(before == "null" || (before.toFloatOrNull() ?: 0f) > 0f)
        fun restore() {
            if (before == "null") shell("settings delete global animator_duration_scale")
            else shell("settings put global animator_duration_scale " + before.toFloat())
        }
        val initial = engine.options.read()
        try {
            engine.options.save(initial.copy(backgroundMotion = true))
            openTool("Alarm screen")
            skipGuide()
            choose("Coast")
            choose("Preview full screen")
            ready("Exit practice")
            val pause = hasContentDescription("Pause background")
            waitFor { ui.onAllNodes(pause).fetchSemanticsNodes().size == 1 }
            expectMovement()
            shell("settings put global animator_duration_scale 0")
            waitFor { ui.onAllNodes(pause).fetchSemanticsNodes().isEmpty() }
            expectStill()
            // Re-enable through WindowManager. Deleting a previously unset key alone
            // doesn't consistently reset the scale that Android already applied.
            shell("settings put global animator_duration_scale 1.0")
            waitFor { ui.onAllNodes(pause).fetchSemanticsNodes().size == 1 }
            expectMovement()
            choose("Exit practice")
        } finally {
            restore()
            engine.options.save(initial)
        }
    }

    @Test
    fun bothLandscapesMovePauseAndRespectAStoredOptOut() {
        val store = engine.options
        val initial = store.read()
        val alarms = engine.data.value.alarms
        try {
            store.save(initial.copy(backgroundMotion = true))
            openTool("Alarm screen")
            skipGuide()
            for (face in listOf(AlarmFace.AURORA, AlarmFace.COAST)) {
                choose(face.label())
                choose("Preview full screen")
                ready("Exit practice")
                expectMovement()
                shot(face.name.lowercase())
                viewFor(5600)
                backgroundButton("Pause background")
                expectStill()
                backgroundButton("Resume background")
                expectMovement()
                choose("Exit practice")
            }
            val motion = hasText("Animate backgrounds") and isToggleable()
            reveal(motion)
            ui.onNode(motion).assertIsOn().performClick().assertIsOff()
            shot("motion")
            ui.activityRule.scenario.recreate()
            ready("Preview full screen")
            assertFalse(store.read().backgroundMotion)
            choose("Preview full screen")
            ready("Exit practice")
            ui.onNodeWithContentDescription("Pause background").assertDoesNotExist()
            expectStill()
            choose("Exit practice")
            assertEquals(alarms, engine.data.value.alarms)
        } finally {
            store.save(initial)
        }
    }
}
