package app.bridgealarm

import android.app.AlarmManager
import androidx.compose.ui.test.*
import java.time.LocalTime
import org.junit.Assert.*
import org.junit.Test

/** Seed only this disposable phone. Exercise the same writer as the ringing activity. */
class FinishedAlarmTest : ToolFlow() {
    private val id = "test-studio-morning"
    private val label = "Morning walk"

    private fun current() = engine.data.value.alarms.singleOrNull { it.id == id }

    private fun readyToSave(text: String) {
        val action = hasText(text) and isEnabled()
        waitFor { ui.onAllNodes(action).fetchSemanticsNodes().size == 1 }
        ui.onNode(action).performClick()
    }

    private fun nextAlarm() =
        ui.activity.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime

    private fun stopped(daily: Boolean, action: (Alarm) -> Unit) {
        check(current() == null)
        val before = nextAlarm()
        skipGuide()
        val db = Store.open(ui.activity.createDeviceProtectedStorageContext())
        val dao = db.records()
        val clock = LocalTime.now().withSecond(0).withNano(0).toString()
        val now = System.currentTimeMillis()
        val original =
            Alarm(
                id,
                label,
                now,
                Task.MATH,
                state = State.RINGING,
                daily = daily,
                clock = clock,
                days = if (daily) 127 else 0,
                phrase = "Ready for my walk",
            )
        try {
            dao.put(original)
            engine.complete(id)
            waitFor { current()?.state == if (daily) State.ARMED else State.DONE }
            action(original)
        } finally {
            if (current()?.active == true) {
                engine.modify(id, true)
                waitFor { current() == null }
            } else {
                // A direct delete skips the engine. Release anything it armed for this row.
                current()?.let {
                    if (it.active)
                        ui.activity.getSystemService(AlarmManager::class.java)
                            .cancel(engine.operation(it))
                }
                dao.remove(original)
                engine.refresh()
                waitFor { current() == null }
            }
            db.close()
        }
        // Later classes share this device without clearing it. Leave no alarm armed with Android.
        assertEquals("Android's next alarm changed", before, nextAlarm())
    }

    @Test
    fun aCompletedDailyAlarmStaysEditableAtItsNextTime() =
        stopped(true) { original ->
            val next = checkNotNull(current())
            assertEquals(original.nextLocal(original.fire), next.fire)
            assertEquals(original.id, next.id)
            assertEquals(127, next.days)
            assertTrue(next.completedAt >= original.fire)
            // A stopped repeating alarm says so and names its next time.
            ready("Stopped today · Next: " + day(next.fire) + " " + ui.activity.time(next.fire))
            reveal(hasText("Edit"))
            shot("daily-again")
            tap("Edit")
            ready("Personal alarm")
            val labelField = hasSetTextAction() and hasText("Label")
            ui.onNode(labelField).performScrollTo().performClick()
            ui.waitForIdle()
            // Renaming a math alarm should not briefly disable Save while waiting
            // for a phrase that this challenge never uses.
            ui.mainClock.autoAdvance = false
            try {
                ui.onNode(labelField).performTextReplacement("Early walk")
                ui.mainClock.advanceTimeByFrame()
                ui.onNode(labelField).assertTextContains("Early walk")
                ui.onNodeWithText("Save").assertIsEnabled()
            } finally {
                ui.mainClock.autoAdvance = true
            }
            readyToSave("Save")
            waitFor { current()?.title == "Early walk" && current()?.state == State.ARMED }
            assertEquals(next.fire, current()?.fire)
            assertEquals(1, engine.data.value.alarms.count { it.id == original.id })
        }

    @Test
    fun aFinishedOneTimeAlarmCanBeEditedWithoutRearmingItOnCancel() =
        stopped(false) { original ->
            val done = checkNotNull(current())
            assertTrue(done.completedAt >= original.fire)
            reveal(hasText("Recent"))
            shot("recent-reuse")
            reveal(hasText("Edit & reuse"))
            tap("Edit & reuse")
            ready("Personal alarm")
            tap("Cancel")
            assertEquals(State.DONE, current()?.state)
            reveal(hasText("Edit & reuse"))
            tap("Edit & reuse")
            ready("Personal alarm")
            pick("Daily")
            readyToSave("Schedule again")
            waitFor { current()?.state == State.ARMED }
            val saved = checkNotNull(current())
            assertEquals(original.id, saved.id)
            assertEquals(original.phrase, saved.phrase)
            assertEquals(original.task, saved.task)
            assertEquals(127, saved.days)
            assertTrue(saved.daily)
            assertTrue(saved.fire > original.fire)
            assertEquals(1, engine.data.value.alarms.count { it.id == original.id })
        }
}
