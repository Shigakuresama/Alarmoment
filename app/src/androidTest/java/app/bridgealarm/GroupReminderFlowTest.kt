package app.bridgealarm

import android.app.AlarmManager
import androidx.compose.ui.test.*
import java.time.ZonedDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

/** Local group projection and real AlarmManager registrations. The APK has no service URL. */
class GroupReminderFlowTest : ToolFlow() {
    @Test
    fun oneGuestChangesAndRestoresOnlyThisPhonesNextAlert() {
        val service = ui.activity.groups()
        check(
            BuildConfig.SHARING_ORIGIN.isEmpty() &&
                ui.activity.packageName == "app.bridgealarm.dev",
        )
        check(service.state.value.view == null && service.access.mode.value == SharingMode.ASK)
        check(engine.data.value.alarms.none { it.active || it.shared })
        val now = System.currentTimeMillis()
        val target =
            ZonedDateTime.now()
                .plusHours(4)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
                .toInstant()
                .toEpochMilli()
        val event = SharedTime("run/day1", 2, target, title = "Trail run", alarm = "run")
        val second = event.copy(id = "run/day2", at = target + 86_400_000)
        val group =
            AlarmGroup(
                "runners",
                "Saturday club",
                "alex",
                "sam",
                2,
                0,
                true,
                events = listOf(event, second),
                team = true,
            )
        val view = SharedView("test-sam", "sam", listOf(group), now)
        val alarmManager = ui.activity.getSystemService(AlarmManager::class.java)
        fun row(e: SharedTime = event) = engine.data.value.alarms.singleOrNull { it.event == e.id }
        fun refresh() = engine.useGroups(view).get(15, TimeUnit.SECONDS)
        fun openEditor() {
            val label = "Adjust on this phone"
            if (ui.onAllNodesWithText(label).fetchSemanticsNodes().isEmpty())
                choose("Scheduled on this phone")
            ready(label)
            choose(label)
            ready("This occurrence only")
        }
        fun applyHere() = choose("Apply on this phone")
        fun delivery() =
            refresh().let { receipts ->
                List(receipts.length()) { receipts.getJSONObject(it) }
                    .single { it.getString("event") == event.id }
            }
        val original = service.state.value
        try {
            skipGuide()
            assertTrue(service.access.choose(true))
            val loaded = CountDownLatch(1)
            service.refresh { loaded.countDown() }
            check(loaded.await(12, TimeUnit.SECONDS))
            service.state.value = GroupState(view = view, ready = true, offline = true)
            refresh()
            waitFor { row()?.state == State.ARMED && row(second)?.state == State.ARMED }
            assertEquals(target, alarmManager.nextAlarmClock?.triggerTime)
            ready("Scheduled on this phone")
            openEditor()
            choose("Ring early")
            ready("Apply")
            fun set(unit: String, amount: String) =
                ui.onNodeWithContentDescription(unit)
                    .performScrollTo()
                    .performTextReplacement(amount)
            set("Hours", "1")
            set("Minutes", "05")
            set("Seconds", "30")
            val early = target - 3_930_000
            ready("Preview · " + ui.activity.stamp(early))
            assertEquals(target, row()?.fire)
            tap("Apply")
            ready("This phone · " + ui.activity.stamp(early))
            val button = hasText("Apply on this phone")
            reveal(button)
            ui.onNode(button).assertIsEnabled()
            shot("group-local-time")
            assertEquals(target, row()?.fire)
            applyHere()
            waitFor { row()?.fire == early && row()?.state == State.ARMED }
            val receipt = delivery()
            assertEquals("personal", receipt.getString("state"))
            assertEquals(early, receipt.getLong("at"))
            assertEquals(early, alarmManager.nextAlarmClock?.triggerTime)
            assertEquals(target, row()?.start)
            assertEquals(second.at, row(second)?.fire)
            assertEquals(view, service.state.value.view)
            ui.activityRule.scenario.recreate()
            ready(ui.activity.time(early))
            ui.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
            shot("group-local-saved")
            openEditor()
            choose("Use group time")
            ready("This phone · " + ui.activity.stamp(target))
            applyHere()
            waitFor { row()?.fire == target && row()?.state == State.ARMED }
            assertFalse(checkNotNull(row()).custom)
            assertEquals("armed", delivery().getString("state"))
            assertEquals(target, alarmManager.nextAlarmClock?.triggerTime)
            assertEquals(second.at, row(second)?.fire)
            // Let just the draft expire. The committed reminder must remain untouched.
            openEditor()
            choose("Ring early")
            ready("Apply")
            // On a cold CI emulator the three picker edits alone can take over 12 seconds.
            // Leave time to reach the button, and keep the deadline clear of the minute tick.
            val earliest = System.currentTimeMillis() / 1000L + 35L
            val expiry = (if (earliest % 60 in 53L..59L) earliest + 10L else earliest) * 1000L
            val lead = ((target - expiry) / 1000L).toInt()
            check(lead in 1..MAX_ADVANCE_SECONDS)
            set("Hours", (lead / 3600).toString())
            set("Minutes", ((lead / 60) % 60).toString())
            set("Seconds", (lead % 60).toString())
            tap("Apply")
            reveal(button)
            val remaining = expiry - System.currentTimeMillis()
            check(remaining > 0) { "The picker missed the test deadline by ${-remaining} ms" }
            ui.onNode(button).assertIsEnabled()
            ui.waitUntil("Expired group reminder", remaining + 4500L) {
                System.currentTimeMillis() >= expiry &&
                    ui.onAllNodes(button and isNotEnabled()).fetchSemanticsNodes().isNotEmpty()
            }
            reveal(hasText("That alert time has passed. Choose a shorter advance."))
            ui.onNode(button).assertIsNotEnabled()
            shot("group-expired")
            assertEquals(target, row()?.fire)
            assertEquals(target, alarmManager.nextAlarmClock?.triggerTime)
        } finally {
            service.state.value = original
            engine.useGroups(null).get(15, TimeUnit.SECONDS)
            service.access.disable()
            waitFor { engine.data.value.alarms.none { it.shared } }
        }
    }
}
