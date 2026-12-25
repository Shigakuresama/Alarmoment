package app.bridgealarm

import android.content.ContentValues
import android.provider.MediaStore
import androidx.compose.ui.test.*
import androidx.test.filters.SdkSuppress
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Run last with a fresh local-only profile. The test writes only its own synthetic document. */
@SdkSuppress(minSdkVersion = 29)
class StudioBackupTest : ToolFlow() {
    private fun apply(set: RestoreSet): RestoreReport? {
        val completed = ArrayBlockingQueue<List<RestoreReport?>>(1)
        engine.restorePaused(set) { completed.offer(listOf(it)) }
        return checkNotNull(completed.poll(12, TimeUnit.SECONDS)).single()
    }

    @Test
    fun encryptedFileRequiresAdultChoiceAndRestoresPausedOnlyOnce() {
        val a = ui.activity
        val access = a.groups().access
        assertEquals(SharingMode.ASK, access.mode.value)
        val alarm =
            Alarm(
                "backup-example",
                "Garden",
                1000,
                Task.MEMORY,
                daily = true,
                days = 31,
                clock = "06:30",
                state = State.ARMED,
            )
        val reminder =
            BubbleEntry(
                "backup-bubble",
                BubbleRule(
                    "Stretch",
                    enabled = true,
                    textOpacity = 55,
                    speedPercent = 150,
                    color = BubbleColor.FOREST,
                    effect = BubbleEffect.PULSE,
                ),
            )
        val items = RestoreSet(listOf(alarm), listOf(reminder))
        val decoded = BackupArchive.decode(BackupArchive.encode(items), System.currentTimeMillis())
        assertNull(apply(decoded))
        openTool("Cloud backup")
        ready("When were you born?")
        ui.onNodeWithText("Quick guide", substring = true).assertDoesNotExist()
        ui.onNodeWithText("adult", substring = true, ignoreCase = true).assertDoesNotExist()
        ui.onNodeWithText("Privacy policy").assertExists()
        ui.onNodeWithText("Save encrypted file").assertDoesNotExist()
        fill("Month", "5")
        fill("Day", "14")
        fill("Year", "1991")
        choose("Continue")
        ready("Optional online tools")
        assertFalse(access.allowed)
        choose("Enable account tools")
        ready(guideStep(1, 2))
        skipGuide()
        ready("Encrypted backup")
        shot("backup-tools")
        val uri =
            checkNotNull(
                a.contentResolver.insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    ContentValues().apply {
                        put(
                            MediaStore.Downloads.DISPLAY_NAME,
                            "Alarmoment-${System.currentTimeMillis()}.alarmoment",
                        )
                        put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    },
                ),
            )
        try {
            val pass = "fictional garden example".toCharArray()
            val bytes = BackupArchive.lock(items, pass)
            assertFalse(String(bytes).contains("Garden"))
            runBlocking { BackupStorage.save(a, uri, bytes) }
            val reread = runBlocking { BackupStorage.load(a, uri) }
            assertArrayEquals(bytes, reread)
            val restore = BackupArchive.unlock(reread, pass)
            pass.fill('\u0000')
            assertEquals(RestoreReport(1, 1), apply(restore))
            assertEquals(RestoreReport(0, 0), apply(restore))
            val row = engine.data.value.alarms.single { it.id == archiveId(alarm.id) }
            assertEquals(State.PAUSED, row.state)
            assertEquals(0L, row.armed)
            assertFalse(row.active)
            assertEquals("06:30", row.clock)
            val added = checkNotNull(a.bubbles.current(archiveId(reminder.id)))
            assertEquals(reminder.rule.copy(enabled = false), added.rule)
            assertEquals(0L, added.history.next)
            choose("Save encrypted file")
            ready("Protect your backup")
            ui.onNodeWithText("Encrypt & save").assertIsNotEnabled()
            // Android keeps this window out of pictures.
            staysAboveKeyboard("Backup passphrase", "Encrypt & save", "Cancel")
            tap("Cancel")
        } finally {
            a.contentResolver.delete(uri, null, null)
        }
    }
}
