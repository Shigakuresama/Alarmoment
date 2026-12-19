package app.bridgealarm

import android.content.Intent
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.*
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import java.time.LocalTime
import org.junit.Assert.*
import org.junit.Test

/**
 * Home-screen widget and Quick Settings tile. Needs notifications and exact alarms allowed. The tile
 * case sets and restores its own Display over other apps access.
 */
class HomeShortcutsFlowTest : ToolFlow() {
    private val app
        get() = ui.activity.application as BridgeApp

    private fun shell(cmd: String) =
        ParcelFileDescriptor.AutoCloseInputStream(
                InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd),
            )
            .bufferedReader()
            .use { it.readText() }

    private fun overlay(mode: String) =
        shell("appops set ${app.packageName} SYSTEM_ALERT_WINDOW $mode")

    @Test
    fun widgetFollowsTheScheduleAndPlusOpensANewAlarm() {
        val id = "studio-widget-water"
        // Three hours ahead: never rings during the test.
        val clock = LocalTime.now().plusHours(3).withSecond(0).withNano(0).toString().take(5)
        engine.manual(id, "Bring the water", clock, 0, Task.PHRASE, null, "", ManualPhrase.FIXED, "I am awake")
        waitFor { engine.data.value.alarms.any { it.id == id && it.state == State.ARMED } }
        val fire = engine.data.value.alarms.first { it.id == id }.fire
        val model = AlarmWidget.model(app)
        assertEquals(app.time(fire), model.time)
        assertEquals(day(fire) + " · Bring the water", model.detail)
        assertEquals("New alarm", model.newAlarm)

        // Home's own guide stays composed in the activity window behind the editor's full-screen
        // dialog, where a person never sees it. Skip it first, as EditorLayoutTest does, so only
        // the editor's guide remains for the test to find.
        skipGuide()
        // The widget's + sends this intent. It opens a blank personal alarm editor.
        val before = ui.activity
        ui.runOnUiThread {
            before.startActivity(
                Intent(before, MainActivity::class.java)
                    .setAction(AlarmWidget.NEW_ALARM)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        ready("Manual alarm")
        // One editor, in the same activity: the intent arrives through onNewIntent.
        assertEquals(1, ui.onAllNodesWithText("Manual alarm").fetchSemanticsNodes().size)
        val resumed = ui.runOnUiThread {
            ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).toList()
        }
        assertEquals(listOf(before), resumed)
        skipGuide()
        // A blank draft, not the existing alarm.
        assertTrue(
            ui.onAllNodes(hasSetTextAction() and hasText("Bring the water"))
                .fetchSemanticsNodes()
                .isEmpty(),
        )
        captureScreen("widget-new-alarm")

        engine.enabled(id, false)
        waitFor { engine.data.value.alarms.none { it.id == id && it.active } }
        assertFalse(AlarmWidget.model(app).detail.contains("Bring the water"))
    }

    @Test
    @SdkSuppress(minSdkVersion = 30)
    fun tileSharesThePauseAndResumesOnlyThoseReminders() {
        val store = app.bubbles
        val on = "studio-tile-water"
        val off = "studio-tile-stretch"
        try {
            overlay("default")
            store.update(on, BubbleRule(text = "Bring the water", enabled = true))
            store.update(off, BubbleRule(text = "Stretch", enabled = false))
            // Without Display over other apps the tile only opens the Bubble reminder screen.
            assertEquals(BubbleTileMode.SETUP, BubbleTile.mode(app))
            ui.runOnUiThread { assertFalse(BubbleTile.tap(app)) }
            assertTrue(store.current(on)!!.rule.enabled)

            overlay("allow")
            ui.runOnUiThread { store.setOutside(true) }
            waitFor(details = { BubbleTile.mode(app).name }) { BubbleTile.mode(app) == BubbleTileMode.ON }

            // Tapping an active tile is the notification's Pause reminders.
            ui.runOnUiThread { assertTrue(BubbleTile.tap(app)) }
            assertFalse(store.current(on)!!.rule.enabled)
            waitFor { !store.running.value }
            assertEquals(BubbleTileMode.PAUSED, BubbleTile.mode(app))

            // Resuming brings back only what the pause turned off.
            ui.runOnUiThread { assertTrue(BubbleTile.tap(app)) }
            assertTrue(store.current(on)!!.rule.enabled)
            assertFalse(store.current(off)!!.rule.enabled)
            waitFor { BubbleTile.mode(app) == BubbleTileMode.ON }

            // The notification action pauses through the same store, so the tile can resume it.
            app.startService(
                Intent(app, BubbleOverlayService::class.java).setAction(BubbleAccess.PAUSE),
            )
            waitFor { BubbleTile.mode(app) == BubbleTileMode.PAUSED }
            ui.runOnUiThread { assertTrue(BubbleTile.tap(app)) }
            waitFor { BubbleTile.mode(app) == BubbleTileMode.ON }

            // A reminder switched back on by hand is the person's choice; nothing is left to resume.
            ui.runOnUiThread { store.pauseAll() }
            store.update(on, store.current(on)!!.rule.copy(enabled = true))
            assertTrue(store.paused.value.isEmpty())
        } finally {
            ui.runOnUiThread {
                store.delete(on)
                store.delete(off)
                store.setOutside(false)
            }
            overlay("default")
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 30)
    fun aServiceStartCancelledBeforeItRunsDoesNotCrash() {
        val store = app.bubbles
        val id = "studio-tile-quick"
        try {
            overlay("allow")
            store.update(id, BubbleRule(text = "Bring the water", enabled = false))
            ui.runOnUiThread { store.setOutside(true) }
            waitFor { !store.running.value }
            // Asking Android for the service, then pausing before it starts, in one main-thread
            // turn: the service only sees the pause. A tile tap followed by a quick pause, or a
            // switch turned on and straight off, does the same.
            ui.runOnUiThread {
                assertTrue(store.paused.value.isEmpty())
                store.update(id, store.current(id)!!.rule.copy(enabled = true))
                store.pauseAll()
            }
            // Android stops the app at once if a promised foreground service stops without it.
            Thread.sleep(3000)
            assertFalse(store.running.value)
            assertEquals(BubbleTileMode.PAUSED, BubbleTile.mode(app))
        } finally {
            ui.runOnUiThread {
                store.delete(id)
                store.setOutside(false)
            }
            overlay("default")
        }
    }
}
