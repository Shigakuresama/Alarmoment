package app.bridgealarm

import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

class BubbleLightingTest : PhoneFlow() {
    @Test
    fun switchingLightTargetsRestoresEachOriginalOpacity() {
        val a = ui.activity
        ui.runOnUiThread { a.setContent { BridgeTheme { BubbleSettings(a) } } }
        tap(if (a.bubbles.reminders.value.isEmpty()) "Create reminder" else "Add reminder")
        choose("Customize")
        fun opacity(label: String) =
            ui.onNodeWithContentDescription(label)
                .fetchSemanticsNode()
                .config[SemanticsProperties.ProgressBarRangeInfo]
                .current
                .toInt()
        fun checkLevels(bg: Int, letters: Int) {
            assertEquals(bg, opacity("Bubble opacity"))
            assertEquals(letters, opacity("Text opacity"))
        }
        checkLevels(75, 95)
        choose("Both")
        checkLevels(40, 40)
        choose("Text")
        checkLevels(75, 40)
        choose("Off")
        checkLevels(75, 95)
    }
}
