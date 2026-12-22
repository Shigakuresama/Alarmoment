package app.bridgealarm

import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AppearanceFlowTest : ToolFlow() {
    @Test
    fun switchingModesKeepsSettingsOpen() {
        tab("Settings")
        ready("Alarm setup")
        val original = Appearance.selected(ui.activity)
        try {
            for (choice in listOf(Appearance.DARK, Appearance.LIGHT, Appearance.PHONE)) {
                val target = hasText(choice.label()) and isSelectable()
                reveal(target)
                ui.onNode(target).performClick()
                ui.waitUntil(15000) {
                    ui.runOnUiThread {
                        val activity = ui.activity
                        val night = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                        activity.hasWindowFocus() && Appearance.selected(activity) == choice &&
                            (choice == Appearance.PHONE || (night == Configuration.UI_MODE_NIGHT_YES) == (choice == Appearance.DARK))
                    }
                }
                reveal(target)
                ui.onNode(target).assertIsSelected()
            }
        } finally {
            ui.runOnUiThread {
                if (Appearance.selected(ui.activity) != original) original.select(ui.activity)
            }
        }
    }
}

class EmojiPickerTest {
    @get:Rule val ui = createComposeRule()

    @Test
    fun keyboardAndGridShareTheSavedPicture() {
        val entry = mutableStateOf(Category("sample", "Studio", 0, "work"))
        ui.setContent {
            BridgeTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    CategoryBadge(entry.value)
                    CategoryStylePicker(entry.value, {}, { entry.value = entry.value.copy(glyph = it) })
                }
            }
        }
        ui.onNode(hasText(tr("Emoji", "Emojis")) and isSelectable()).performScrollTo().performClick()
        val field = ui.onNode(hasSetTextAction())
        field.performScrollTo().performTextReplacement("😀😀")
        ui.runOnIdle { assertEquals("work", entry.value.glyph) }
        field.performTextReplacement("😀")
        ui.runOnIdle { assertEquals("emoji:😀", entry.value.glyph) }
        ui.onNode(hasContentDescription("💼") and isSelectable()).performScrollTo().performClick()
        ui.runOnIdle { assertEquals("emoji:💼", entry.value.glyph) }
        ui.onNode(hasContentDescription("💼") and !isSelectable()).assertExists()
    }
}
