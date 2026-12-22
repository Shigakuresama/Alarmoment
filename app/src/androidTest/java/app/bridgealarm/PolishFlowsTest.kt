package app.bridgealarm

import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.*
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

/** Quick sound test, the ring warning, Describe it and Duplicate, with fictitious alarms. */
class PolishFlowsTest : ToolFlow() {
    private val warning = "Your next alarm may not ring as expected"

    private fun shell(cmd: String) =
        ParcelFileDescriptor.AutoCloseInputStream(
                InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd),
            )
            .bufferedReader()
            .use { it.readText() }

    /** Store personal alarms directly, then let the engine schedule them. */
    private fun seeded(vararg rows: Alarm, action: () -> Unit) {
        val db = Store.open(ui.activity.createDeviceProtectedStorageContext())
        val ids = rows.map { it.id }.toSet()
        try {
            rows.forEach { db.records().put(it) }
            engine.refresh()
            waitFor { ids.all { id -> engine.data.value.alarms.any { it.id == id && it.state == State.ARMED } } }
            action()
        } finally {
            val created =
                engine.data.value.alarms
                    .filter { it.id in ids || it.title.startsWith("Bring the water") }
                    .map { it.id }
                    .toSet()
            created.forEach { engine.modify(it, true) }
            waitFor { engine.data.value.alarms.none { it.id in created } }
            db.close()
        }
    }

    private fun personal(id: String, title: String, inMinutes: Long, daily: Boolean = false): Alarm {
        val now = System.currentTimeMillis()
        val clock =
            java.time.LocalTime.now()
                .plusMinutes(inMinutes)
                .withSecond(0)
                .withNano(0)
                .toString()
        val days = if (daily) 127 else 0
        return Alarm(
            id,
            title,
            manualTiming(null, clock, days, now).at,
            Task.MATH,
            daily = daily,
            days = days,
            clock = clock,
        )
    }

    @Test
    fun quickSoundTestRingsInFifteenSecondsAndCanBeCancelled() {
        skipGuide()
        assertTrue(ui.activity.exact())
        assertTrue(engine.data.value.alarms.none { it.soundTest })
        tab("Settings")
        ready("Alarm setup")
        choose("Alarm setup")
        ready("Run setup guide")
        reveal(hasText("Test in 15 seconds"))
        // The longer test stays available as a second choice.
        reveal(hasText("Test in 2 minutes"))
        reveal(hasText("Test in 15 seconds"))
        shot("sound-test-quick")
        try {
            tap("Test in 15 seconds")
            waitFor { engine.data.value.alarms.singleOrNull { it.soundTest }?.state == State.ARMED }
            val left = engine.data.value.alarms.single { it.soundTest }.fire - System.currentTimeMillis()
            assertTrue("Rings in $left ms", left in 1..15_000)
            reveal(hasText("Cancel test"))
            tap("Cancel test")
            waitFor { engine.data.value.alarms.none { it.soundTest } }
        } finally {
            val row = engine.data.value.alarms.firstOrNull { it.soundTest }
            if (row?.state == State.RINGING) {
                engine.complete(TEST_ALARM_ID)
                waitFor { engine.data.value.alarms.single { it.soundTest }.state == State.DONE }
                engine.finishSoundTest(false)
            } else engine.cancelSoundTest()
            waitFor { engine.data.value.alarms.none { it.soundTest } }
        }
    }

    @Test
    fun ringWarningStaysHiddenOnAHealthyPhoneAndNamesMissingLockScreenAccess() {
        skipGuide()
        val app = ui.activity.packageName
        seeded(personal("test-polish-risk", "Bring the water", 90)) {
            reveal(hasText("Bring the water", substring = true))
            ui.onNodeWithText(warning).assertDoesNotExist()
            if (android.os.Build.VERSION.SDK_INT < 34) return@seeded
            shell("appops set $app USE_FULL_SCREEN_INTENT deny")
            try {
                ui.activityRule.scenario.recreate()
                readyHome()
                reveal(hasText(warning))
                ui.onNodeWithText(
                        "With the phone locked, the alarm may sound without lighting up the screen.",
                    )
                    .assertIsDisplayed()
                ui.onNodeWithText("Allow full-screen alarms").assertIsDisplayed()
                shot("ring-warning")
            } finally {
                shell("appops set $app USE_FULL_SCREEN_INTENT allow")
                ui.activityRule.scenario.recreate()
            }
            readyHome()
            ui.onNodeWithText(warning).assertDoesNotExist()
        }
    }

    @Test
    fun describeItFillsANewAlarmWithoutSavingIt() {
        skipGuide()
        val before = engine.data.value.alarms
        ui.onNodeWithContentDescription("Add alarm").performClick()
        ready("Manual alarm")
        ready("Describe it")
        choose("Describe it")
        fill("Describe an alarm", "Weekdays at 7 am with memory")
        ui.onNode(hasSetTextAction() and hasText("Describe an alarm")).performImeAction()
        ready("Filled in from your words. Check the time, days and challenge before saving.")
        val at = manualTiming(null, "07:00", Pattern.WEEKDAYS.days, System.currentTimeMillis()).at
        ui.onNodeWithText("Next · " + ui.activity.stamp(at), substring = true).assertExists()
        ui.onNode(hasSetTextAction() and hasText("Label")).assertTextContains("My alarm")
        shot("describe-filled")
        tap("Cancel")
        assertEquals(before, engine.data.value.alarms)
    }

    @Test
    fun duplicateCreatesASecondEditableRow() {
        skipGuide()
        val first = personal("test-polish-first", "Morning train", 30)
        val original = personal("test-polish-copy", "Bring the water", 150, daily = true)
        seeded(first, original) {
            val row = hasText("Bring the water", substring = true) and hasClickAction()
            reveal(row)
            ui.onNode(row).performClick()
            reveal(hasContentDescription("Duplicate"))
            act("Duplicate")
            ready("Manual alarm")
            ui.onNode(hasSetTextAction() and hasText("Label"))
                .assertTextContains("Bring the water (copy)")
            shot("duplicate-editor")
            val copies = { engine.data.value.alarms.filter { it.title == "Bring the water (copy)" } }
            // Nothing exists yet, and Cancel leaves only the original.
            val before = engine.data.value.alarms
            assertTrue(copies().isEmpty())
            tap("Cancel")
            // Alarms keeps its scroll position, so the header with the add button can be off screen.
            ui.waitUntil("The copy editor closes", 10000) {
                countWhileResumed { ui.onAllNodesWithText("Save copy") } == 0
            }
            assertEquals(before, engine.data.value.alarms)
            reveal(hasContentDescription("Duplicate"))
            act("Duplicate")
            ready("Manual alarm")
            val save = hasText("Save copy") and isEnabled()
            ui.waitUntil(10000) { ui.onAllNodes(save).fetchSemanticsNodes().size == 1 }
            ui.onNode(save).performClick()
            waitFor { copies().singleOrNull()?.state == State.ARMED }
            val copy = copies().single()
            assertNotEquals(original.id, copy.id)
            assertEquals(original.clock, copy.clock)
            assertEquals(original.days, copy.days)
            assertEquals(original.task, copy.task)
            assertTrue(engine.data.value.alarms.any { it.id == original.id && it.state == State.ARMED })
            reveal(hasContentDescription("Edit Bring the water (copy)"))
            reveal(hasContentDescription("Edit Bring the water"))
            shot("duplicate-rows")
        }
    }

    @Test
    fun deletingAPersonalAlarmAsksFirst() {
        skipGuide()
        val first = personal("test-polish-first", "Morning train", 30)
        val daily = personal("test-polish-delete", "Bring the water", 150, daily = true)
        seeded(first, daily) {
            val row = hasText("Bring the water", substring = true) and hasClickAction()
            reveal(row)
            ui.onNode(row).performClick()
            reveal(hasContentDescription("Skip next alarm"))
            reveal(hasContentDescription("Delete alarm"))
            shot("card-actions")
            act("Delete alarm")
            ready("Delete alarm?")
            ui.onNodeWithText("This removes every future ring.").assertExists()
            shot("delete-confirm")
            tap("Keep alarm")
            assertTrue(engine.data.value.alarms.any { it.id == daily.id && it.state == State.ARMED })
            reveal(hasContentDescription("Delete alarm"))
            act("Delete alarm")
            ready("Delete alarm?")
            ui.onNode(hasText("Delete alarm") and hasAnyAncestor(isDialog())).performClick()
            waitFor { engine.data.value.alarms.none { it.id == daily.id } }
        }
    }
}
