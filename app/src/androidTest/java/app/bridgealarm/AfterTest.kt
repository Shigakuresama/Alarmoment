package app.bridgealarm

import android.app.NotificationManager
import java.time.LocalTime
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

/** Isolated, unlocked test phone with notifications and exact alarms allowed. No sound or torch. */
class AfterTest : PhoneFlow() {
    @Test fun manualEditPreservesActionsAndAssistantStartsEmpty() {
        val id = UUID.randomUUID().toString()
        val name = "Read " + id.take(8)
        val clock = LocalTime.now().plusHours(3).toString().take(5)
        val actions = AfterActions(speak = true).encode()
        fun row() = engine.data.value.alarms.find { it.id == id }
        try {
            engine.manual(id, "Read", clock, 0, Task.MATH, null, "", ManualPhrase.FIXED, "Read now", after = actions)
            waitFor { row()?.after == actions && engine.manualSave.value?.pending == false }
            engine.manual(UUID.randomUUID().toString(), "Walk", clock, 0, Task.MATH, id, "", ManualPhrase.FIXED, "Walk now")
            waitFor { row()?.title == "Walk" }
            assertEquals(actions, row()?.after)
            engine.manualBatch(listOf(AlarmIdea(name, clock, 0, Task.MATH, true)))
            waitFor { engine.data.value.alarms.any { it.title == name } }
            assertEquals("", engine.data.value.alarms.single { it.title == name }.after)
        } finally {
            engine.removeBatch(engine.data.value.alarms.filter { it.id == id || it.title == name }.map { it.id })
        }
    }

    @Test fun tryRoutinePostsSilentNamedNotification() {
        val manager = ui.activity.getSystemService(NotificationManager::class.java)
        val name = "Read " + UUID.randomUUID().toString().take(8)
        try {
            ui.runOnUiThread { startAfter(ui.activity, AfterActions(routine = name), "Walk") }
            waitFor { manager.activeNotifications.any { it.tag == "after" && it.notification.extras.getString("android.title") == name } }
            assertNull(manager.getNotificationChannel("after").sound)
        } finally {
            manager.cancel("after", 1)
        }
    }
}
