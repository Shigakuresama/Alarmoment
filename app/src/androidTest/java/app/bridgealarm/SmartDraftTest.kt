package app.bridgealarm

import android.app.AlarmManager
import androidx.compose.ui.test.*
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class SmartDraftTest : ToolFlow() {
    @Test
    fun spokenTimeWarnsOfAnOverlapAndKeepsItsExactAdvanceThroughSave() {
        val original = engine.data.value.alarms.map { it.id }.toSet()
        check(engine.data.value.alarms.none { it.active })
        val db = Store.open(ui.activity.createDeviceProtectedStorageContext())
        val tomorrow = LocalDate.now().plusDays(1)
        val target =
            tomorrow.atTime(7, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val earlier = 15 * 60_000L
        val overlap = "Two alarms at the same time"
        val fixture =
            Alarm(
                "assistant-overlap",
                "Existing alarm",
                target,
                Task.CODE,
                leadSeconds = 3930,
                clock = "07:30",
                scheduledDay = tomorrow.toEpochDay(),
            )
        fun created() = engine.data.value.alarms.filter { it.id !in original }
        fun existing() = created().singleOrNull { it.id == fixture.id }
        fun added() = created().singleOrNull { it.id != fixture.id }
        try {
            check(fixture.id !in original)
            db.records().put(fixture)
            engine.refresh()
            waitFor { existing()?.state == State.ARMED }
            openTool("Alarm assistant")
            skipGuide()
            fill(
                "Describe an alarm",
                // Pasted input can encode ñ and ó as two code units each.
                "Man\u0303ana a las siete y media con 1 hora 5 minutos y 30 segundos de anticipacio\u0301n para trabajar",
            )
            ui.onNodeWithContentDescription("Send request").performClick()
            ready("Morning or evening?")
            choose("AM")
            ready(overlap)
            // No challenge was asked for, so the draft keeps the usual one.
            ready("Simple dismiss")
            ready(ui.activity.time(fixture.fire))
            reveal(hasText("Draft · not scheduled"))
            shot("smart-overlap")
            assertNull(added())
            choose("Review alarm")
            ready("Personal alarm")
            ready(earlyLabel(3930))
            ui.onNode(hasText(overlap) and hasAnyAncestor(isDialog())).assertExists()
            tap("Cancel")
            ready("Review alarm")
            choose("15 minutes earlier")
            ui.onNodeWithText(overlap).assertDoesNotExist()
            choose("Use code + math")
            ready("Code + math")
            ui.activityRule.scenario.recreate()
            ready(ui.activity.time(fixture.fire - earlier))
            reveal(hasText("Draft · not scheduled"))
            shot("smart-early")
            choose("Review alarm")
            ready("Personal alarm")
            ready(earlyLabel(3930))
            ui.onNode(
                    hasText(ui.activity.time(fixture.fire - earlier), substring = true) and
                        hasAnyAncestor(isDialog()),
                )
                .assertExists()
            assertNull(added())
            val save = hasText("Save") and isEnabled()
            waitFor { ui.onAllNodes(save).fetchSemanticsNodes().size == 1 }
            ui.onNode(save).performClick()
            waitFor { added()?.state == State.ARMED }
            val saved = checkNotNull(added())
            assertEquals("07:15", saved.clock)
            assertEquals(tomorrow.toEpochDay(), saved.scheduledDay)
            assertEquals(3930, saved.leadSeconds)
            assertEquals(fixture.fire - earlier, saved.fire)
            assertEquals("Trabajar", saved.title)
            assertEquals(Task.COMBO, saved.task)
            assertEquals(fixture.fire, existing()?.fire)
            val manager = ui.activity.getSystemService(AlarmManager::class.java)
            assertEquals(saved.fire, manager.nextAlarmClock?.triggerTime)
            ready(ui.activity.time(saved.fire))
            shot("smart-saved")
        } finally {
            for (row in created()) engine.modify(row.id, true)
            waitFor { created().isEmpty() }
            db.close()
        }
    }

    @Test
    fun previewMovesToTomorrowWhenTheAdvanceExpiresWithoutSaving() {
        openTool("Alarm assistant")
        skipGuide()
        val before = engine.data.value.alarms
        val now = java.time.ZonedDateTime.now().withNano(0)
        val first = now.plusSeconds(10)
        val target = first.plusMinutes(1).withSecond(0)
        val seconds = 60 - first.second
        val time = target.toLocalTime().toString()
        fill("Describe an alarm", "Every day at $time with $seconds seconds early")
        ui.onNodeWithContentDescription("Send request").performClick()
        val at = first.toInstant().toEpochMilli()
        val initial = day(at) + " · " + earlyLabel(seconds)
        val following = "Tomorrow · " + earlyLabel(seconds)
        if (System.currentTimeMillis() + 1500 < at) ready(initial)
        ready(following, 20000)
        assertEquals(before, engine.data.value.alarms)
    }
}
