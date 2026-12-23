package app.bridgealarm

import android.content.Context
import android.content.res.Configuration
import android.graphics.Region
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class BubbleFeaturesDeviceTest {
    @get:Rule val ui = createComposeRule()

    @Test
    fun directionPadSelectsEveryPath() {
        ui.setContent {
            BridgeTheme {
                var direction by remember { mutableStateOf(BubbleDirection.MIX) }
                DirectionPad(direction) { direction = it }
            }
        }
        for (item in BubbleDirection.entries) {
            ui.onNodeWithText(item.label()).performClick().assertIsSelected()
        }
    }

    @Test
    fun safeTextRectangleStaysInsideEveryPath() {
        for (shape in BubbleShape.entries) {
            for ((w, h) in listOf(300 to 100, 300 to 300, 300 to 600)) {
                val region = Region()
                region.setPath(shape.path(w.toFloat(), h.toFloat(), 26f), Region(0, 0, w, h))
                if (shape == BubbleShape.BURST) {
                    val tips =
                        (1 until w).count { region.contains(it, 2) && !region.contains(it - 1, 2) }
                    if (w == 3 * h) assertTrue("Only $tips tips along the wide edge", tips > 6)
                    assertFalse(region.contains(w / 100, h / 20))
                    assertFalse(region.contains(w - w / 100, h - h / 20))
                }
                val x = (w * shape.side).toInt() + if (shape == BubbleShape.CARD) 18 else 6
                val top = (h * shape.top).toInt() + 7
                val end = h - (h * shape.bottom).toInt() - 7
                for (y in top until end) {
                    assertTrue("$shape at $y", region.contains(x, y) && region.contains(w - x, y))
                }
            }
        }
    }

    @Test
    fun burstFitsTheLongestReminderAtDoubleFontSize() {
        val message = "Trae el agua ".repeat(6) + "ya"
        val size = mutableStateOf(BubbleSize.SMALL)
        ui.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, 2f),
            ) {
                BridgeTheme {
                    DriftingBubble(
                        BubbleRule(
                            text = message,
                            size = size.value,
                            shape = BubbleShape.BURST,
                            direction = BubbleDirection.STILL,
                        ),
                        sample = false,
                        pause = {},
                        done = {},
                    )
                }
            }
        }
        for (option in BubbleSize.entries) {
            ui.runOnIdle { size.value = option }
            val layouts = mutableListOf<TextLayoutResult>()
            ui.onNodeWithText(message).assertIsDisplayed().performSemanticsAction(
                SemanticsActions.GetTextLayoutResult,
            ) {
                it(layouts)
            }
            val layout = layouts.single()
            assertFalse(option.name, layout.hasVisualOverflow)
            assertEquals(message.length, layout.getLineEnd(layout.lineCount - 1))
        }
    }

    @Test
    fun widgetShowsTotalAndOverflowAtDoubleFontSize() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val config = Configuration(app.resources.configuration).apply { fontScale = 2f }
        val context: Context = app.createConfigurationContext(config)
        val rows =
            List(7) { WidgetBubble("Á", android.graphics.Color.BLUE, 1234, "Árbol", "Árbol") }
        ui.runOnIdle {
            for ((w, h) in listOf(110 to 40, 240 to 144)) {
                val parent = FrameLayout(context)
                val view =
                    BubbleWidget.views(context, rows, w.toFloat(), h.toFloat())
                        .apply(context, parent)
                fun exact(dp: Int) =
                    View.MeasureSpec.makeMeasureSpec(
                        (dp * context.resources.displayMetrics.density).toInt(),
                        View.MeasureSpec.EXACTLY,
                    )
                view.measure(exact(w), exact(h))
                view.layout(0, 0, view.measuredWidth, view.measuredHeight)
                val tally = view.findViewById<LinearLayout>(R.id.widget_tally)
                assertTrue(view.findViewById<TextView>(R.id.widget_total).text.contains("8638"))
                assertEquals(if (h == 40) 2 else 3, tally.childCount)
                val badge = view.findViewById<TextView>(R.id.widget_bubble_count)
                assertEquals("×1234", badge.text.toString())
                assertTrue(
                    badge.paint.measureText(badge.text.toString()) <=
                        badge.width - badge.paddingLeft - badge.paddingRight + 1,
                )
                assertTrue(tally.right <= view.width && tally.bottom <= view.height)
                assertTrue(
                    view
                        .findViewById<TextView>(R.id.widget_bubble_more)
                        .text
                        .startsWith(if (h == 40) "+6" else "+5"),
                )
                if (h > 40)
                    assertEquals(
                        "Árbol",
                        view.findViewById<TextView>(R.id.bubble_title).text.toString(),
                    )
            }
        }
    }

    /**
     * Draws the widget at launcher sizes, day and night. The list names each reminder with its count
     * at the end of the row, and no count covers the letter in a circle.
     */
    @Test
    fun widgetNamesEachReminderWithItsCountDayAndNight() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val reminders =
            listOf(
                    BubbleRule("Bring the water", color = BubbleColor.OCEAN, enabled = true),
                    BubbleRule("Stretch for a minute", color = BubbleColor.BERRY, enabled = true),
                    BubbleRule("Call home", enabled = true),
                    BubbleRule("Read a page", color = BubbleColor.FOREST, enabled = true),
                    BubbleRule("Take a walk", color = BubbleColor.SUNSET, enabled = true),
                )
                .mapIndexed { i, rule -> BubbleEntry("qa-widget-$i", rule) }
        val counts = reminders.withIndex().associate { (i, item) -> item.id to i + 1 }
        val rows = widgetBubbles(reminders, counts) { it.tint().toArgb() }
        for (night in listOf(false, true)) {
            val config =
                Configuration(app.resources.configuration).apply {
                    fontScale = 1f
                    uiMode =
                        (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                            if (night) Configuration.UI_MODE_NIGHT_YES
                            else Configuration.UI_MODE_NIGHT_NO
                }
            val context = app.createConfigurationContext(config)
            for ((w, h) in listOf(110 to 40, 236 to 60, 236 to 150, 320 to 250)) {
                val density = context.resources.displayMetrics.density
                val width = (w * density).toInt()
                val height = (h * density).toInt()
                val picture =
                    ui.runOnIdle {
                        val view =
                            BubbleWidget.views(context, rows, w.toFloat(), h.toFloat())
                                .apply(context, FrameLayout(context))
                        fun exact(px: Int) =
                            View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY)
                        view.measure(exact(width), exact(height))
                        view.layout(0, 0, width, height)
                        val letter = view.findViewById<TextView>(R.id.widget_bubble_letter)
                        val count = view.findViewById<TextView>(R.id.widget_bubble_count)
                        assertEquals("B", letter.text.toString())
                        assertEquals("×1", count.text.toString())
                        val place = android.graphics.Rect()
                        fun place(part: View) =
                            android.graphics.Rect(0, 0, part.width, part.height).also {
                                (view as android.view.ViewGroup).offsetDescendantRectToMyCoords(part, it)
                            }
                        place.set(place(letter))
                        // The drawn letter, not its whole box.
                        val glyph = android.graphics.Rect()
                        letter.paint.getTextBounds("B", 0, 1, glyph)
                        val baseline = place.top + letter.baseline
                        assertTrue(
                            "$w x $h: the count starts at ${place(count)}, the letter ends at $baseline",
                            place(count).top >= baseline + glyph.bottom ||
                                place(count).left >= place.right,
                        )
                        if (h > 100)
                            assertTrue(place(count).left > width / 2 && place(count).right <= width)
                        android.graphics.Bitmap.createBitmap(
                                width,
                                height,
                                android.graphics.Bitmap.Config.ARGB_8888,
                            )
                            .also { view.draw(android.graphics.Canvas(it)) }
                    }
                val name = "bubble-widget-$w-$h-" + if (night) "night" else "day"
                java.io.File(app.filesDir, "$name.png").outputStream().use {
                    picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                }
            }
        }
    }
}
