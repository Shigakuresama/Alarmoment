package app.bridgealarm

import android.os.Looper
import android.os.MessageQueue
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class LandscapePacingTest {
    @get:Rule val ui = createComposeRule()

    @Test
    fun slowLandscapeLeavesRoomForInput() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("isolated") == "yes")
        lateinit var view: View
        ui.setContent {
            val current = LocalView.current
            SideEffect { view = current }
            SceneLandscape(
                AlarmFace.AURORA,
                Modifier.fillMaxSize(),
                moving = true,
                thumbnail = false,
            )
        }
        ui.waitForIdle()
        // Add the cost of a slow renderer to existing draws only. Stop after two
        // seconds, even if the animation prevents the main queue from going idle.
        var end = 0L
        var frames = 0
        var idle = 0
        val observer = ViewTreeObserver.OnDrawListener {
            if (SystemClock.uptimeMillis() < end) {
                frames++
                SystemClock.sleep(56)
            }
        }
        val queue = MessageQueue.IdleHandler {
            if (frames > 0 && SystemClock.uptimeMillis() < end) idle++
            true
        }
        val device = InstrumentationRegistry.getInstrumentation()
        device.runOnMainSync {
            end = SystemClock.uptimeMillis() + 2000L
            view.viewTreeObserver.addOnDrawListener(observer)
            Looper.myQueue().addIdleHandler(queue)
        }
        try {
            Thread.sleep(2200)
        } finally {
            device.runOnMainSync {
                view.viewTreeObserver.removeOnDrawListener(observer)
                Looper.myQueue().removeIdleHandler(queue)
            }
        }
        val report = "Frames on slow renderer: $frames, idle opportunities: $idle"
        assertTrue(report, frames >= 4)
        assertTrue(report, idle > 0)
    }
}
