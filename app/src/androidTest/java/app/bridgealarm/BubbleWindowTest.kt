package app.bridgealarm

import android.content.Intent
import android.view.WindowManager
import android.view.inspector.WindowInspector
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.filters.SdkSuppress
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

/** Only run with overlay and usage access on the empty emulator's launcher. */
@SdkSuppress(minSdkVersion = 30)
class BubbleWindowTest : ToolFlow() {
    @Test
    fun overlayRespectsTextAndBackgroundOpacityIndependently() {
        val context = ui.activity.applicationContext
        ui.runOnUiThread {
            ui.activity.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        }
        runBlocking(Dispatchers.Main) {
            withTimeout(6_000) {
                while (BubbleForeground(context).check() != null) delay(100)
            }
            for ((text, background) in listOf(50 to 25, 20 to 100, 100 to 60)) {
                val rule =
                    BubbleRule(
                        text = "Take a break",
                        direction = BubbleDirection.STILL,
                        opacity = background,
                        textOpacity = text,
                    )
                val window = BubbleWindow(context)
                val display = async { window.show(rule) { true } }
                try {
                    withTimeout(4_000) {
                        while (true) {
                            val view =
                                WindowInspector.getGlobalWindowViews().firstOrNull {
                                    val params = it.layoutParams as? WindowManager.LayoutParams
                                    params?.type ==
                                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY &&
                                        params.alpha > 0f &&
                                        it.isShown
                                } as? FrameLayout
                            if (view != null) {
                                val alpha = (view.layoutParams as WindowManager.LayoutParams).alpha
                                val label = view.getChildAt(0) as TextView
                                assertEquals(rule.text, label.text.toString())
                                assertTrue(alpha <= .8f)
                                assertEquals(
                                    minOf(rule.textAlpha, alpha),
                                    label.alpha * alpha,
                                    .001f,
                                )
                                assertEquals(
                                    minOf(background / 100f, alpha),
                                    view.background.alpha / 255f * alpha,
                                    .005f,
                                )
                                break
                            }
                            if (display.isCompleted)
                                fail("Window could not be shown: " + display.await())
                            delay(50)
                        }
                    }
                } finally {
                    display.cancelAndJoin()
                    window.hide()
                }
            }
        }
    }
}
