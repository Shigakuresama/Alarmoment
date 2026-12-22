package app.bridgealarm

import android.app.NotificationManager
import android.media.AudioManager
import java.time.LocalTime
import java.util.UUID
import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Test

/** Isolated, unlocked test phone with notifications and exact alarms allowed. No sound or torch. */
class AfterTest : PhoneFlow() {
    @Test
    fun manualEditPreservesActionsAndAssistantStartsEmpty() {
        val id = UUID.randomUUID().toString()
        val name = "Read " + id.take(8)
        val clock = LocalTime.now().plusHours(3).toString().take(5)
        val actions = AfterActions(speak = true).encode()
        fun row() = engine.data.value.alarms.find { it.id == id }
        try {
            engine.manual(
                id,
                "Read",
                clock,
                0,
                Task.MATH,
                null,
                "",
                ManualPhrase.FIXED,
                "Read now",
                after = actions,
            )
            waitFor { row()?.after == actions && engine.manualSave.value?.pending == false }
            engine.manual(
                UUID.randomUUID().toString(),
                "Walk",
                clock,
                0,
                Task.MATH,
                id,
                "",
                ManualPhrase.FIXED,
                "Walk now",
            )
            waitFor { row()?.title == "Walk" }
            assertEquals(actions, row()?.after)
            engine.manualBatch(listOf(AlarmIdea(name, clock, 0, Task.MATH, true)))
            waitFor { engine.data.value.alarms.any { it.title == name } }
            assertEquals("", engine.data.value.alarms.single { it.title == name }.after)
        } finally {
            engine.removeBatch(
                engine.data.value.alarms.filter { it.id == id || it.title == name }.map { it.id },
            )
        }
    }

    @Test
    fun tryRoutinePostsSilentNamedNotification() {
        val audio = ui.activity.getSystemService(AudioManager::class.java)
        val stream = AudioManager.STREAM_MUSIC
        val original = audio.getStreamVolume(stream)
        val maximum = audio.getStreamMaxVolume(stream)
        val percent = if (original > maximum / 2) 30 else 60
        val expected = (maximum * percent / 100f).roundToInt()
        assertNotEquals(original, expected)
        assertEquals(
            android.content.pm.PackageManager.PERMISSION_DENIED,
            ui.activity.checkSelfPermission(android.Manifest.permission.MODIFY_AUDIO_SETTINGS),
        )
        val manager = ui.activity.getSystemService(NotificationManager::class.java)
        val name = "Read " + UUID.randomUUID().toString().take(8)
        try {
            ui.runOnUiThread {
                startAfter(ui.activity, AfterActions(routine = name, volume = percent), "Walk")
            }
            waitFor {
                manager.activeNotifications.any {
                    it.tag == "after" && it.notification.extras.getString("android.title") == name
                }
            }
            assertEquals(expected, audio.getStreamVolume(stream))
            assertNull(manager.getNotificationChannel("after").sound)
        } finally {
            manager.cancel("after", 1)
            audio.setStreamVolume(stream, original, 0)
            assertEquals(original, audio.getStreamVolume(stream))
        }
    }
}
