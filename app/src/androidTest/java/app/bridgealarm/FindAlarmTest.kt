package app.bridgealarm

import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

class FindAlarmTest : ToolFlow() {
    @Test
    fun spanishSearchCanBeClearedAndCancelled() {
        skipGuide()
        val db = Store.open(ui.activity.createDeviceProtectedStorageContext())
        val dao = db.records()
        val row =
            Alarm(
                "test-search-es",
                "Café",
                System.currentTimeMillis() + 3600000,
                Task.PHRASE,
                clock = "06:00",
            )
        check(engine.data.value.alarms.isEmpty())
        try {
            dao.put(row)
            engine.refresh()
            waitFor { engine.data.value.alarms.singleOrNull()?.state == State.ARMED }
            switchLocale("es")
            readyHome()
            val filters = hasContentDescription("Filtrar alarmas")
            reveal(filters)
            ui.onNode(filters).performClick()
            ready("Aplicar filtros")
            val label = hasSetTextAction() and hasText("Nombre de la alarma")
            ui.onNode(label).performScrollTo().performClick()
            ui.onNode(label).performTextReplacement("cafe")
            shot("find-keyboard")
            ui.onNode(label).assertIsDisplayed().assertIsFocused()
            ui.onNodeWithText("Aplicar filtros").assertIsDisplayed()
            ui.onNode(label).performImeAction()
            ui.onNodeWithContentDescription("Borrar nombre").performScrollTo().performClick()
            ui.onNode(label).assertTextContains("")
            choose("Completadas hoy")
            tap("Aplicar filtros")
            val empty = hasText("No hay alarmas con estos filtros")
            reveal(empty)
            shot("find-empty")
            choose("Ver todas")
            reveal(filters)
            ui.onNode(filters).performClick()
            ready("Aplicar filtros")
            fill("Nombre de la alarma", "otra")
            ui.onNode(label).performImeAction()
            androidx.test.espresso.Espresso.pressBack()
            // A slow keyboard can consume Back even after the IME action.
            try {
                ui.waitUntil(1500L) { ui.onAllNodes(label).fetchSemanticsNodes().isEmpty() }
            } catch (_: ComposeTimeoutException) {
                if (ui.onAllNodes(label).fetchSemanticsNodes().isNotEmpty()) {
                    androidx.test.espresso.Espresso.pressBack()
                }
            }
            // The list behind the sheet already says “Todas”. Wait for the sheet and its
            // keyboard window to give Home control before triggering the language change.
            ui.waitUntil("The search field closes on Back", 10000L) {
                ui.onAllNodes(label).fetchSemanticsNodes().isEmpty()
            }
            awaitMainWindow(ui.activity)
            ready("Todas")
            ui.onNodeWithContentDescription("Quitar filtros").assertDoesNotExist()
            switchLocale("")
            // At 200% text the restored list can start at the filter, below the header.
            ready("All alarms")
            ui.onNodeWithContentDescription("Clear filters").assertDoesNotExist()
            reveal(hasContentDescription("Add alarm"))
            ui.onNodeWithContentDescription("Add alarm").assertIsDisplayed()
        } finally {
            engine.modify(row.id, true)
            waitFor { engine.data.value.alarms.none { it.id == row.id } }
            db.close()
        }
    }

    @Test
    fun savingADailyAlarmKeepsEveryFilterThatStillApplies() {
        skipGuide()
        val db = Store.open(ui.activity.createDeviceProtectedStorageContext())
        val dao = db.records()
        check(engine.data.value.alarms.isEmpty())
        val now = System.currentTimeMillis()
        val clock =
            java.time.LocalTime.now()
                .plusHours(2)
                .withMinute(30)
                .withSecond(0)
                .withNano(0)
                .toString()
        val whenDue = manualTiming(null, clock, 127, now).at
        val earlier =
            Alarm("test-edit-first", "Morning train", now + 600_000, Task.MATH, clock = "07:00")
        val alarm =
            Alarm(
                "test-edit-today",
                "Café",
                whenDue,
                Task.MATH,
                daily = true,
                days = 127,
                clock = clock,
                completedAt = now,
            )
        try {
            dao.put(earlier)
            dao.put(alarm)
            engine.refresh()
            waitFor { engine.data.value.alarms.count { it.state == State.ARMED } == 2 }
            val before = engine.data.value.alarms.associate { it.id to it.fire }
            val filters = hasContentDescription("Filter alarms")
            reveal(filters)
            ui.onNode(filters).performClick()
            ready("Apply filters")
            fill("Alarm name", "cafe")
            ui.onNode(hasSetTextAction() and hasText("Alarm name")).performImeAction()
            choose("Completed today")
            tap("Apply filters")
            ready("Outside this filter · Show all")

            fun rename(from: String, to: String) {
                val target = hasContentDescription("Edit $from")
                reveal(target)
                ui.onNode(target).performClick()
                ready("Manual alarm")
                fill("Label", to)
                tap("Save")
                waitFor { engine.data.value.alarms.any { it.id == alarm.id && it.title == to } }
                ui.waitUntil(5000) {
                    ui.onAllNodesWithText("Manual alarm").fetchSemanticsNodes().isEmpty()
                }
                ui.waitForIdle()
                ui.onNodeWithContentDescription("Edit $to").assertIsDisplayed()
                reveal(filters)
                ui.onNodeWithContentDescription("Clear filters").assertIsDisplayed()
            }
            rename("Café", "Café mañana")
            ui.onNodeWithText("cafe · Completed today").assertIsDisplayed()
            rename("Café mañana", "Study")
            ui.onNodeWithText("Completed today").assertIsDisplayed()
            ui.activityRule.scenario.recreate()
            ready("Outside this filter · Show all")
            reveal(hasContentDescription("Edit Study"))
            ui.onNodeWithContentDescription("Edit Study").assertIsDisplayed()
            assertEquals(before, engine.data.value.alarms.associate { it.id to it.fire })
            assertEquals(now, engine.data.value.alarms.single { it.id == alarm.id }.completedAt)
        } finally {
            listOf(earlier, alarm).forEach { engine.modify(it.id, true) }
            waitFor { engine.data.value.alarms.none { it.id.startsWith("test-edit-") } }
            db.close()
        }
    }

    @Test
    fun findTodaysDailyAlarmEvenWhenSomethingElseRingsFirst() {
        skipGuide()
        val db = Store.open(ui.activity.createDeviceProtectedStorageContext())
        val dao = db.records()
        check(engine.data.value.alarms.isEmpty())
        val start = java.time.LocalDate.now().plusDays(1).atTime(7, 0)
        fun sample(index: Int, name: String, finished: Boolean = false): Alarm {
            val date = start.plusHours(index.toLong())
            return Alarm(
                "test-find-$index",
                name,
                date.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
                Task.MATH,
                daily = true,
                days = 127,
                clock = date.toLocalTime().toString(),
                completedAt = if (finished) System.currentTimeMillis() else 0L,
            )
        }
        val rows =
            listOf(
                sample(0, "Morning train"),
                sample(1, "Café en casa"),
                sample(2, "Café con Eva", true),
                sample(3, "Walking", true),
            )
        try {
            rows.forEach { dao.put(it) }
            engine.refresh()
            waitFor { engine.data.value.alarms.count { it.state == State.ARMED } == rows.size }
            val before = engine.data.value.alarms.associate { it.id to it.fire }
            val target = hasContentDescription("Edit Café con Eva")
            val filters = hasContentDescription("Filter alarms")
            reveal(filters)
            ui.onNode(filters).performClick()
            ready("Apply filters")
            fill("Alarm name", "cafe")
            val field = hasSetTextAction() and hasText("Alarm name")
            ui.onNode(field).performImeAction()
            choose("Completed today")
            ui.onNodeWithText("Completed today").assertIsSelected()
            shot("find-name")
            tap("Apply filters")
            ready("Outside this filter · Show all")
            ui.activityRule.scenario.recreate()
            ready("Outside this filter · Show all")
            reveal(target)
            ui.onNodeWithContentDescription("Edit Café en casa").assertDoesNotExist()
            ui.onNodeWithContentDescription("Edit Walking").assertDoesNotExist()
            ui.onNodeWithText("Stopped today · Next: ", substring = true).assertExists()
            fits("cafe · Completed today", 3)
            shot("find-completed")
            ui.onNode(target).performClick()
            ready("Manual alarm")
            ui.onNode(hasSetTextAction() and hasText("Label")).assertTextContains("Café con Eva")
            tap("Cancel")
            ready("Outside this filter · Show all")
            val clear = hasContentDescription("Clear filters")
            reveal(clear)
            ui.onNode(clear).performClick()
            reveal(hasContentDescription("Edit Café en casa"))
            assertEquals(before, engine.data.value.alarms.associate { it.id to it.fire })
            assertTrue(engine.data.value.alarms.all { it.state == State.ARMED })
        } finally {
            rows.forEach { engine.modify(it.id, true) }
            waitFor { engine.data.value.alarms.none { it.id.startsWith("test-find-") } }
            db.close()
        }
    }
}
