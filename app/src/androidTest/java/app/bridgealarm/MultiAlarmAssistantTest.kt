package app.bridgealarm

import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

/** One request makes several drafts. Nothing is saved before Create, and Undo removes the batch. */
class MultiAlarmAssistantTest : ToolFlow() {
    @Test
    fun threeDraftsRemoveOneCreateTwoThenUndo() {
        val original = engine.data.value.alarms.map { it.id }.toSet()
        fun added() = engine.data.value.alarms.filter { it.id !in original }
        openTool("Alarm assistant")
        skipGuide()
        fill("Describe an alarm", "Weekdays 6:00 with math, 6:15 with QR and 6:30 with memory")
        ui.onNodeWithContentDescription("Send request").performClick()
        ready("Review alarms (3)")
        reveal(hasText("Create 3 alarms"))
        shot("multi-review")
        assertTrue("Nothing is saved before Create", added().isEmpty())
        // The QR draft is second. Remove it.
        val remove = ui.onAllNodesWithText("Remove")
        assertEquals(3, remove.fetchSemanticsNodes().size)
        remove[1].performScrollTo().performClick()
        ready("Review alarms (2)")
        assertTrue(added().isEmpty())
        reveal(hasText("Create 2 alarms"))
        try {
            tap("Create 2 alarms")
            waitFor(20000) { added().size == 2 && added().all { it.state == State.ARMED } }
            val rows = added().sortedBy { it.clock }
            assertEquals(listOf("06:00", "06:30"), rows.map { it.clock })
            assertEquals(listOf(Task.MATH, Task.MEMORY), rows.map { it.task })
            assertTrue(rows.all { it.manual && it.days == Pattern.WEEKDAYS.days })
            ready("Created 2 alarms")
            // Both new rows are in the Alarms list.
            rows.forEach { reveal(hasText(ui.activity.time(it.fire), substring = true)) }
            reveal(hasText(ui.activity.time(rows.first().fire), substring = true))
            shot("multi-created")
            tap("Undo")
            waitFor { added().isEmpty() }
            ui.onAllNodesWithText("Created 2 alarms").assertCountEquals(0)
        } finally {
            val left = added().map { it.id }
            if (left.isNotEmpty()) {
                engine.removeBatch(left)
                waitFor { added().isEmpty() }
            }
        }
    }
}
