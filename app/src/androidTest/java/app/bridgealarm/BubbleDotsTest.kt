package app.bridgealarm

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inspector.WindowInspector
import android.widget.TextView
import androidx.test.filters.SdkSuppress
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

/** Only run with overlay access on the empty emulator's launcher. */
@SdkSuppress(minSdkVersion = 30)
class BubbleDotsTest : ToolFlow() {
    private fun circleWindow(): View? =
        WindowInspector.getGlobalWindowViews().firstOrNull {
            (it.layoutParams as? WindowManager.LayoutParams)?.title ==
                "Alarmoment persistent reminder"
        }

    private fun texts(view: View): List<TextView> =
        when (view) {
            is TextView -> listOf(view)
            is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
            else -> emptyList()
        }

    private fun shown(view: View, text: String) =
        texts(view).firstOrNull { it.text.toString() == text && it.isShown }

    @Test
    fun persistentCircleShowsTheCountOpensAndLeavesWhenHidden() {
        val app = ui.activity.application as BridgeApp
        ui.runOnUiThread {
            ui.activity.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        }
        runBlocking(Dispatchers.Main) {
            withTimeout(6_000) { while (ui.activity.hasWindowFocus()) delay(100) }
            val entry =
                BubbleEntry(
                    "studio-test-dot",
                    BubbleRule(
                        text = "  bring the water ",
                        enabled = true,
                        opacity = 60,
                        persistent = true,
                        dock = BubbleDock.TOP_LEFT,
                    ),
                )
            assertTrue(entry.active)
            val pins = mapOf(entry.id to null as DotSpot?)
            val dots = BubbleDots(app, app.bubbles)
            try {
                dots.sync(listOf(entry), pins, mapOf(entry.id to 4), allowed = true)
                val root = withTimeout(4_000) { while (circleWindow() == null) delay(50); circleWindow()!! }
                val params = root.layoutParams as WindowManager.LayoutParams
                val bounds = (app.getSystemService(WindowManager::class.java)).currentWindowMetrics.bounds
                assertTrue(params.x < bounds.width() / 2 && params.y < bounds.height() / 2)
                withTimeout(4_000) { while (shown(root, "B") == null) delay(50) }
                assertNotNull(shown(root, "×4"))
                val circle = shown(root, "B")!!.parent as View
                assertTrue(circle.contentDescription.contains("Shown 4 times today"))

                circle.performClick()
                withTimeout(4_000) { while (shown(root, "bring the water") == null) delay(50) }
                assertNotNull(shown(root, "4 times today"))
                assertNull(shown(root, "B"))

                // Hidden while typing or in paused full screen: no window is left to catch touches.
                dots.sync(listOf(entry), pins, mapOf(entry.id to 4), allowed = false)
                assertNull(circleWindow())
                dots.sync(listOf(entry), pins, mapOf(entry.id to 5), allowed = true)
                val back = withTimeout(4_000) { while (circleWindow() == null) delay(50); circleWindow()!! }
                withTimeout(4_000) { while (shown(back, "×5") == null) delay(50) }

                // Closing or deleting the reminder removes the pin, and with it the circle.
                dots.sync(listOf(entry), emptyMap(), emptyMap(), allowed = true)
                assertNull(circleWindow())
            } finally {
                dots.close()
            }
        }
    }
}
