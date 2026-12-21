package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class BackupArchiveTest {
    private val alarm =
        Alarm(
            "my-old-local-id",
            "SYNTHETIC_LABEL",
            1000L,
            Task.MEMORY,
            daily = true,
            days = 31,
            clock = "07:15",
            sound = "file-not-to-export",
            state = State.ARMED,
        )
    private val reminder =
        BubbleEntry(
            "reminder",
            BubbleRule(
                text = "PRIVATE_STRETCH",
                enabled = true,
                textOpacity = 55,
                speedPercent = 150,
                color = BubbleColor.AURORA,
                effect = BubbleEffect.SHIMMER,
            ),
            BubbleHistory(222, 111),
        )
    private val input =
        RestoreSet(
            listOf(
                alarm,
                alarm.copy(id = "2", source = "calendar-secret", title = "EVENT"),
                alarm.copy(id = "3", source = "group:secret", title = "GROUP"),
                alarm.copy(id = TEST_ALARM_ID, title = "TEST"),
                alarm.copy(id = "4", state = State.DONE, title = "HISTORY"),
            ),
            listOf(reminder),
        )

    @Test
    fun allowListExcludesConnectionsAndMediaAndRestoresPausedOnly() {
        val plain = BackupArchive.encode(input)
        val json = String(plain)
        for (secret in
            listOf(
                "file-not-to-export",
                "calendar-secret",
                "GROUP",
                "EVENT",
                "HISTORY",
                "TEST",
                "my-old-local-id",
            )) assertFalse(secret, json.contains(secret))
        val restored = BackupArchive.decode(plain, 123000L)
        val row = restored.alarms.single()
        assertEquals(State.PAUSED, row.state)
        assertTrue(row.manual)
        assertEquals(Task.MEMORY, row.task)
        assertEquals("07:15", row.clock)
        assertEquals(31, row.days)
        assertEquals(archiveId(alarm.id), row.id)
        assertEquals(row.id, archiveId(row.id))
        assertEquals(reminder.rule.copy(enabled = false), restored.reminders.single().rule)
        assertEquals(BubbleHistory(), restored.reminders.single().history)
    }

    @Test
    fun preciseAdvanceRestoresPausedAndOlderBackupsDefaultToTheChosenTime() {
        val selected = alarm.copy(leadSeconds = 3930)
        val encoded = BackupArchive.encode(RestoreSet(listOf(selected), emptyList()))
        val restored = BackupArchive.decode(encoded, 123000L).alarms.single()
        assertEquals(3930, restored.leadSeconds)
        assertEquals(restored.start - 3930_000L, restored.fire)
        assertEquals(State.PAUSED, restored.state)
        val json = org.json.JSONObject(String(encoded))
        val row = json.getJSONArray("alarms").getJSONObject(0)
        row.remove("leadSeconds")
        val legacy = BackupArchive.decode(json.toString().toByteArray(), 123000L).alarms.single()
        assertEquals(0, legacy.leadSeconds)
        assertEquals(legacy.start, legacy.fire)
        for (bad in listOf(-1L, 86400L, 4294967300L)) {
            row.put("leadSeconds", bad)
            assertTrue(
                runCatching { BackupArchive.decode(json.toString().toByteArray(), 123000L) }
                    .isFailure,
            )
        }
    }

    @Test
    fun aValidPassphraseIsRequiredAndEditsAreDetected() {
        val pass = "fictional archive test".toCharArray()
        val a = BackupArchive.lock(input, pass)
        val b = BackupArchive.lock(input, pass)
        assertFalse(a.contentEquals(b))
        assertFalse(String(a).contains("SYNTHETIC_LABEL"))
        assertFalse(String(a).contains("PRIVATE_STRETCH"))
        assertTrue(BackupArchive.read(a.inputStream()).contentEquals(a))
        assertEquals(2, BackupArchive.unlock(a, pass).size)
        assertTrue(
            runCatching { BackupArchive.unlock(a, "different sample value".toCharArray()) }
                .isFailure,
        )
        a[a.size - 2] = (a[a.size - 2].toInt() xor 1).toByte()
        assertTrue(runCatching { BackupArchive.unlock(a, pass) }.isFailure)
    }

    @Test
    fun invalidAndOversizedFilesAreRejected() {
        assertTrue(
            runCatching { BackupArchive.read(ByteArray(BackupArchive.LIMIT + 1).inputStream()) }
                .isFailure,
        )
        assertTrue(
            runCatching { BackupArchive.encode(RestoreSet(emptyList(), emptyList())) }.isFailure,
        )
        assertTrue(runCatching { BackupArchive.read(ByteArray(90).inputStream()) }.isFailure)
        val wrong = String(BackupArchive.encode(input)).replace("07:15", "28:59")
        assertTrue(runCatching { BackupArchive.decode(wrong.toByteArray(), 123000L) }.isFailure)
    }

    @Test
    fun aNewerBackupAsksForAnUpdateInsteadOfBlamingThePassphrase() {
        val current = org.json.JSONObject(String(BackupArchive.encode(input)))
        assertEquals(1, current.getInt("v"))
        val newer = org.json.JSONObject(current.toString()).put("v", 2)
        val error =
            assertThrows(UnsupportedBackupVersionException::class.java) {
                BackupArchive.decode(newer.toString().toByteArray(), 123000L)
            }
        assertTrue(
            error.message ==
                tr(
                    "Update Alarmoment to restore this backup",
                    "Actualiza Alarmoment para restaurar esta copia",
                ),
        )
        val task = org.json.JSONObject(current.toString())
        task.getJSONArray("alarms").getJSONObject(0).put("task", "FUTURE_CHALLENGE")
        assertThrows(UnsupportedBackupVersionException::class.java) {
            BackupArchive.decode(task.toString().toByteArray(), 123000L)
        }
        val older = org.json.JSONObject(current.toString()).put("v", 0)
        assertThrows(IllegalArgumentException::class.java) {
            BackupArchive.decode(older.toString().toByteArray(), 123000L)
        }
    }

    @Test
    fun aWrongPassphraseIsStillADecryptionError() {
        val data = BackupArchive.lock(input, "fictitious passphrase".toCharArray())
        assertThrows(javax.crypto.AEADBadTagException::class.java) {
            BackupArchive.unlock(data, "another passphrase".toCharArray(), 123000L)
        }
    }
}
