package app.bridgealarm

import android.content.Intent
import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.toArgb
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
        ready("Personal alarm")
        // One editor, in the same activity: the intent arrives through onNewIntent.
        assertEquals(1, ui.onAllNodesWithText("Personal alarm").fetchSemanticsNodes().size)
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
            // Without Display over other apps the tile only opens the Bubble reminders screen.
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

    @Test
    fun plusLeavesSilentPracticeForTheEditor() {
        openTool("Challenge library")
        skipGuide()
        ready("Silent practice")
        ui.onNodeWithContentDescription("Practice Memory").performClick()
        ready("Exit practice")
        ui.runOnUiThread {
            ui.activity.startActivity(
                Intent(ui.activity, MainActivity::class.java)
                    .setAction(AlarmWidget.NEW_ALARM)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        ready("Personal alarm")
        waitFor { countWhileResumed { ui.onAllNodesWithText("Exit practice") } == 0 }
        assertEquals(1, ui.onAllNodesWithText("Personal alarm").fetchSemanticsNodes().size)
    }

    /**
     * Inflates the real widget views at launcher sizes, day and night, at normal and 200% font,
     * with four reminders on. The alarm's time and detail must keep room and nothing may spill.
     */
    @Test
    fun widgetLayoutsKeepTheAlarmVisibleAtEverySize() {
        // Alarms ring on whole minutes, so the widget shows hours and minutes only.
        val fire = (System.currentTimeMillis() / 60_000L + 180) * 60_000L
        val alarm = Alarm("studio-layout", "Bring the water", fire, Task.PHRASE, state = State.ARMED)
        val reminders =
            listOf("Bring the water", "Stretch", "Call home", "Read").mapIndexed { i, text ->
                BubbleEntry("studio-layout-$i", BubbleRule(text = text, enabled = true))
            }
        val sizes = listOf(110 to 40, 150 to 60, 210 to 60, 210 to 110, 250 to 180, 320 to 250)
        for (scale in listOf(1f, 2f)) for (night in listOf(false, true)) {
            val config =
                android.content.res.Configuration(app.resources.configuration).apply {
                    fontScale = scale
                    uiMode =
                        (uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or
                            if (night) android.content.res.Configuration.UI_MODE_NIGHT_YES
                            else android.content.res.Configuration.UI_MODE_NIGHT_NO
                }
            val context = app.createConfigurationContext(config)
            assertEquals(scale, context.resources.configuration.fontScale)
            val model =
                widgetModel(
                    listOf(alarm),
                    reminders,
                    reminders.associate { it.id to 3 },
                    { app.time(it) },
                    ::day,
                    { it.tint().toArgb() },
                )
            for ((w, h) in sizes) {
                val density = context.resources.displayMetrics.density
                val width = (w * density).toInt()
                val height = (h * density).toInt()
                val label = "$w x $h dp, font ${scale}x, ${if (night) "night" else "day"}"
                val bitmap =
                    ui.runOnUiThread {
                        val parent = android.widget.FrameLayout(context)
                        val view = AlarmWidget.views(context, model, w.toFloat(), h.toFloat()).apply(context, parent)
                        parent.addView(view, android.widget.FrameLayout.LayoutParams(width, height))
                        val exactly = android.view.View.MeasureSpec.EXACTLY
                        parent.measure(
                            android.view.View.MeasureSpec.makeMeasureSpec(width, exactly),
                            android.view.View.MeasureSpec.makeMeasureSpec(height, exactly),
                        )
                        parent.layout(0, 0, width, height)
                        fun part(id: Int) = view.findViewById<android.view.View>(id)
                        for (id in listOf(R.id.widget_time, R.id.widget_detail)) {
                            val text = part(id)
                            assertTrue("$label: text hidden", text.visibility == android.view.View.VISIBLE && text.width > 0 && text.height > 0)
                        }
                        val time = part(R.id.widget_time) as android.widget.TextView
                        assertEquals(label, app.time(fire), time.text.toString())
                        val tally = part(R.id.widget_tally) as android.view.ViewGroup
                        val add = part(R.id.widget_add)
                        // Right edge in the widget's own coordinates (the views are not attached).
                        fun right(v: android.view.View): Int {
                            var x = v.left
                            var p = v.parent as? android.view.View
                            while (p != null && p !== view) {
                                x += p.left
                                p = p.parent as? android.view.View
                            }
                            return x + v.width
                        }
                        assertTrue("$label: + outside", right(add) <= width)
                        if (tally.visibility == android.view.View.VISIBLE)
                            for (i in 0 until tally.childCount)
                                assertTrue("$label: circle outside", right(tally.getChildAt(i)) <= width)
                        android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
                            .also { view.draw(android.graphics.Canvas(it)) }
                    }
                val name = "widget-$w-$h-${scale.toInt()}x-${if (night) "night" else "day"}"
                java.io.File(app.filesDir, "$name.png").outputStream().use {
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                }
            }
        }
    }
}
