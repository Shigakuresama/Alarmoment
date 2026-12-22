package app.bridgealarm

import android.content.Context
import android.content.res.Configuration
import android.graphics.Region
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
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
                assertTrue(view.findViewById<TextView>(R.id.widget_label).text.contains("8638"))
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
}
