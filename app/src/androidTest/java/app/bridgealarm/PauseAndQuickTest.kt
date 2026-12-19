package app.bridgealarm

import androidx.compose.ui.test.*
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.withId
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.*
import org.junit.Test

/** Pause until a date, a quick +15 min reminder and the Still awake? switch. Fictitious data. */
class PauseAndQuickTest : ToolFlow() {
    private val awakeLabel = "Check I’m awake"

    private fun rows() = engine.data.value.alarms

    private fun personal(id: String, title: String, inMinutes: Long, daily: Boolean): Alarm {
        val clock = LocalTime.now().plusMinutes(inMinutes).withSecond(0).withNano(0).toString()
        val days = if (daily) 127 else 0
        return Alarm(
            id,
            title,
            manualTiming(null, clock, days, System.currentTimeMillis()).at,
            Task.MATH,
            daily = daily,
            days = days,
            clock = clock,
        )
    }

    /** Seed personal alarms, let the engine arm them, and always remove what the test made. */
    private fun seeded(vararg seeds: Alarm, made: Set<String> = emptySet(), action: () -> Unit) {
        val db = Store.open(ui.activity.createDeviceProtectedStorageContext())
        val ids = seeds.map { it.id }.toSet()
        try {
            seeds.forEach { db.records().put(it) }
            engine.refresh()
            waitFor { ids.all { id -> rows().any { it.id == id && it.state == State.ARMED } } }
            action()
        } finally {
            val created =
                rows()
                    .filter { it.id in ids || it.title in made || it.awakeRecheck }
                    .map { it.id }
                    .toSet()
            created.forEach { engine.modify(it, true) }
            waitFor { rows().none { it.id in created } }
            db.close()
        }
    }

    /** A listed alarm has an Edit icon. The featured next alarm has an Edit button instead. */
    private fun openEditor(title: String) {
        val icon = hasContentDescription("Edit $title")
        ui.waitForIdle()
        val listed =
            ui.onAllNodes(icon).fetchSemanticsNodes().isNotEmpty() ||
                runCatching { ui.onNode(hasScrollToIndexAction()).performScrollToNode(icon) }
                    .isSuccess
        if (listed) ui.onNode(icon).performScrollTo().performClick()
        else {
            reveal(hasText("Edit"))
            tap("Edit")
        }
    }

    private fun save() {
        val action = hasText("Save") and isEnabled()
        waitFor { ui.onAllNodes(action).fetchSemanticsNodes().size == 1 }
        ui.onNode(action).performClick()
    }

    @Test
    fun pauseShowsTheDateAndResumeRestoresTheNextAlarm() {
        skipGuide()
        val first = personal("test-pause-first", "Morning train", 30, daily = false)
        val water = personal("test-pause-water", "Bring the water", 150, daily = true)
        seeded(first, water) {
            val armed = rows().single { it.id == water.id }
            val row = hasText("Bring the water", substring = true) and hasClickAction()
            reveal(row)
            ui.onNode(row).performClick()
            reveal(hasText("Pause until…"))
            tap("Pause until…")
            // Android's date picker opens a week ahead. Accept that date.
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click())
            val day = LocalDate.now().plusDays(DEFAULT_PAUSE_DAYS).toEpochDay()
            waitFor {
                rows().singleOrNull { it.id == water.id }?.let {
                    it.pausedUntil == day && it.state == State.ARMED
                } == true
            }
            val paused = rows().single { it.id == water.id }
            assertEquals(day, paused.fire.localDay())
            assertEquals(armed.clock, paused.clock)
            reveal(hasText("Paused until " + pauseDateLabel(day)))
            ui.onNodeWithText("Skip next alarm").assertDoesNotExist()
            reveal(hasText("Change pause date"))
            shot("pause-until")
            reveal(hasText("Resume now"))
            tap("Resume now")
            waitFor {
                rows().singleOrNull { it.id == water.id }?.let {
                    it.pausedUntil == 0L && it.state == State.ARMED
                } == true
            }
            assertEquals(armed.fire, rows().single { it.id == water.id }.fire)
            ui.waitForIdle()
            ui.onNodeWithText("Paused until", substring = true).assertDoesNotExist()
            reveal(hasText("Pause until…"))
        }
    }

    @Test
    fun quickFifteenMinutesCreatesAOneTimeAlarm() {
        skipGuide()
        val title = "Move the laundry"
        seeded(made = setOf(title)) {
            ui.onNodeWithContentDescription("Add alarm").performClick()
            ready("Manual alarm")
            reveal(hasText("+15 min"))
            shot("quick-reminders")
            val before = System.currentTimeMillis()
            tap("+15 min")
            val after = System.currentTimeMillis()
            fill("Label", title)
            save()
            waitFor { rows().singleOrNull { it.title == title }?.state == State.ARMED }
            val saved = rows().single { it.title == title }
            fun expected(now: Long): Long {
                val quick = quickTime(15, now)
                return manualTiming(null, quick.clock, 0, now, scheduledDay = quick.day).at
            }
            assertFalse(saved.daily)
            assertEquals(0, saved.days)
            assertTrue("${saved.fire} < ${expected(before)}", saved.fire >= expected(before))
            assertTrue("${saved.fire} > ${expected(after)}", saved.fire <= expected(after))
            assertTrue(saved.fire >= before + 15 * 60_000L)
            reveal(hasText(title, substring = true))
        }
    }

    @Test
    fun stillAwakeSwitchPersistsAndImUpCancelsTheCheck() {
        skipGuide()
        val title = "Stretch break"
        seeded(made = setOf(title)) {
            ui.onNodeWithContentDescription("Add alarm").performClick()
            ready("Manual alarm")
            fill("Label", title)
            // Daily, so the alarm stays editable after it is stopped below.
            choose("Daily")
            reveal(hasText(awakeLabel))
            ui.onNode(hasText(awakeLabel) and isToggleable()).assertIsOff().performClick()
            ui.onNode(hasText(awakeLabel) and isToggleable()).assertIsOn()
            shot("awake-switch")
            save()
            waitFor { rows().singleOrNull { it.title == title }?.awakeCheck == true }
            val saved = rows().single { it.title == title }
            // Reopening the alarm shows the switch still on.
            openEditor(title)
            ready("Manual alarm")
            reveal(hasText(awakeLabel))
            ui.onNode(hasText(awakeLabel) and isToggleable()).assertIsOn()
            tap("Cancel")
            readyHome()
            // Stop it as the ringing screen would: one check is waiting, quietly, 5 minutes later.
            val db = Store.open(ui.activity.createDeviceProtectedStorageContext())
            try {
                db.records().put(saved.copy(state = State.RINGING))
            } finally {
                db.close()
            }
            val stopped = System.currentTimeMillis()
            engine.complete(saved.id)
            val checkId = awakeIdFor(saved.id)
            waitFor { rows().singleOrNull { it.id == checkId }?.state == State.ARMED }
            val check = rows().single { it.id == checkId }
            assertTrue(check.fire - stopped in (AWAKE_DELAY_MS - 5_000)..(AWAKE_DELAY_MS + 5_000))
            assertEquals(AWAKE_WINDOW_MS, check.start - check.fire)
            assertEquals(1, rows().count { it.awakeRecheck })
            reveal(hasText("Still awake?"))
            shot("awake-check")
            reveal(hasText("I’m up"))
            tap("I’m up")
            waitFor { rows().none { it.awakeRecheck } }
            assertTrue(rows().single { it.id == saved.id }.awakeCheck)
        }
    }
}
