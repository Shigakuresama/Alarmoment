package app.bridgealarm

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.content.edit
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

    /** Android 11 leaves the choice to the app. From Android 12 on, the system has to be told. */
    @Test
    fun aChoiceMadeBeforeAnAndroidUpdateStillApplies() {
        val original = Appearance.selected(ui.activity)
        fun night() = ui.runOnUiThread {
            val mode = ui.activity.resources.configuration.uiMode
            mode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        }
        val saved = ui.activity.createDeviceProtectedStorageContext()
            .getSharedPreferences("wake", Context.MODE_PRIVATE)
        val before = night()
        val chosen = if (before) Appearance.LIGHT else Appearance.DARK
        try {
            saved.edit(commit = true) { putString("appearance", chosen.name) }
            assertEquals(before, night())
            ui.runOnUiThread { ui.activity.application.onCreate() }
            ui.waitUntil(15000) { night() != before }
        } finally {
            ui.runOnUiThread { original.select(ui.activity) }
            ui.waitUntil(15000) { night() == before }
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
        // Pasted without the mark that asks for color, it would be drawn as a one-color letter.
        field.performScrollTo().performTextReplacement("\u263A")
        ui.runOnIdle { assertEquals("emoji:\u263A\uFE0F", entry.value.glyph) }
    }

    /** The picture always keeps the same cream page, whatever the calendar's color or the theme. */
    @Test
    fun theCalendarPageStaysReadableInPaleColors() {
        val choice = mutableStateOf<Int?>(null)
        ui.setContent {
            MaterialTheme(darkColorScheme(primary = Lavender)) {
                Box(Modifier.testTag("page")) {
                    CalendarMark(
                        CalendarChoice("studio", 1, "Studio", "Studio", true, true, calendarColor = choice.value),
                        null,
                    )
                }
            }
        }
        for (color in listOf(null, 0xFFFFFFFF.toInt(), 0xFFF6BF26.toInt())) {
            ui.runOnIdle { choice.value = color }
            val page = ui.onNodeWithTag("page").captureToImage().toPixelMap()
            val dark = (0 until page.width).count { x ->
                val at = page[x, page.height * 26 / 46]
                x in page.width * 9 / 46..page.width * 37 / 46 && at.luminance() < .1f
            }
            assertTrue("$color: $dark", dark > 0)
        }
    }
}
