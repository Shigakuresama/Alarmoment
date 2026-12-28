package app.bridgealarm

import android.app.NotificationManager
import android.media.AudioDeviceInfo
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile
import org.junit.Assert.*
import org.junit.Test

class SpotifyPolicyTest {
    @Test fun activeMediaRoutesIgnoreStaticOutputEntries() {
        val allOutputs =
            listOf(
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
                AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_HDMI,
                AudioDeviceInfo.TYPE_LINE_ANALOG,
                AudioDeviceInfo.TYPE_BLE_HEADSET,
            )
        assertFalse(
            SpotifyPlayer.mediaRoutedElsewhere(
                activeRoutes = listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER),
                allOutputs = allOutputs,
            ),
        )
        assertTrue(
            SpotifyPlayer.mediaRoutedElsewhere(
                activeRoutes = listOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP),
                allOutputs = listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER),
            ),
        )
        assertFalse(
            SpotifyPlayer.mediaRoutedElsewhere(
                activeRoutes =
                    listOf(
                        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
                        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    ),
                allOutputs = allOutputs,
            ),
        )
    }

    @Test fun legacyFallbackUsesAllOutputsWhenActiveRoutesAreUnavailable() {
        assertFalse(
            SpotifyPlayer.mediaRoutedElsewhere(
                activeRoutes = null,
                allOutputs = listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER),
            ),
        )
        assertTrue(
            SpotifyPlayer.mediaRoutedElsewhere(
                activeRoutes = null,
                allOutputs =
                    listOf(
                        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
                        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    ),
            ),
        )
        assertTrue(
            SpotifyPlayer.mediaRoutedElsewhere(
                activeRoutes = emptyList(),
                allOutputs = listOf(AudioDeviceInfo.TYPE_WIRED_HEADSET),
            ),
        )
    }

    @Test fun dndSilencesMediaForNoneAlarmsAndDisallowedPriority() {
        assertFalse(
            SpotifyPlayer.isMediaSilenced(
                NotificationManager.INTERRUPTION_FILTER_ALL,
                sdkInt = 36,
                priorityCategories = 0,
            ),
        )
        assertTrue(
            SpotifyPlayer.isMediaSilenced(
                NotificationManager.INTERRUPTION_FILTER_NONE,
                sdkInt = 36,
                priorityCategories = NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA,
            ),
        )
        assertTrue(
            SpotifyPlayer.isMediaSilenced(
                NotificationManager.INTERRUPTION_FILTER_ALARMS,
                sdkInt = 36,
                priorityCategories = NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA,
            ),
        )
        assertFalse(
            SpotifyPlayer.isMediaSilenced(
                NotificationManager.INTERRUPTION_FILTER_PRIORITY,
                sdkInt = 30,
                priorityCategories = NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA,
            ),
        )
        assertTrue(
            SpotifyPlayer.isMediaSilenced(
                NotificationManager.INTERRUPTION_FILTER_PRIORITY,
                sdkInt = 30,
                priorityCategories = 0,
            ),
        )
        assertTrue(
            SpotifyPlayer.isMediaSilenced(
                NotificationManager.INTERRUPTION_FILTER_PRIORITY,
                sdkInt = 30,
                priorityCategories = null,
            ),
        )
        assertTrue(
            SpotifyPlayer.isMediaSilenced(
                NotificationManager.INTERRUPTION_FILTER_PRIORITY,
                sdkInt = 29,
                priorityCategories = NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA,
            ),
        )
    }

    @Test fun readsStoredMissReasonOnlyWhenMissedIsPresent() {
        val prefs = MemoryPrefs()
        assertNull(SpotifyPlayer.lastMissReason(prefs))

        prefs.edit().putString(SpotifyPlayer.MISSED_REASON, SpotifyPlayer.MissReason.DND.name).apply()
        assertNull(SpotifyPlayer.lastMissReason(prefs))

        prefs.edit().putLong(SpotifyPlayer.MISSED, 123L).apply()
        assertEquals(SpotifyPlayer.MissReason.DND, SpotifyPlayer.lastMissReason(prefs))

        prefs.edit().putString(SpotifyPlayer.MISSED_REASON, "UNKNOWN").apply()
        assertNull(SpotifyPlayer.lastMissReason(prefs))
    }

    @Test fun missMessagesAreDistinctInEnglishAndSpanish() {
        val specific =
            listOf(
                SpotifyPlayer.MissReason.OTHER_OUTPUT,
                SpotifyPlayer.MissReason.DND,
                SpotifyPlayer.MissReason.MUTED_MEDIA,
                SpotifyPlayer.MissReason.NO_SCREEN,
                SpotifyPlayer.MissReason.LOCKED_SILENT,
                SpotifyPlayer.MissReason.OPEN_FAILED,
                SpotifyPlayer.MissReason.DIRECT_BOOT,
                SpotifyPlayer.MissReason.IN_CALL,
            )
        val saved = Locale.getDefault()
        try {
            for (locale in listOf(Locale.ENGLISH, Locale.forLanguageTag("es"))) {
                Locale.setDefault(locale)
                val generic = spotifyMissedMessage(null)
                assertTrue(generic.isNotBlank())
                for (reason in
                    listOf(
                        SpotifyPlayer.MissReason.SILENT,
                        SpotifyPlayer.MissReason.OLD_WINDOW,
                        SpotifyPlayer.MissReason.MUTED_ALARM,
                        SpotifyPlayer.MissReason.NOT_INSTALLED,
                    )) {
                    assertEquals(generic, spotifyMissedMessage(reason))
                }
                val messages = specific.map(::spotifyMissedMessage)
                assertTrue(messages.all(String::isNotBlank))
                assertEquals(specific.size, messages.toSet().size)
                assertFalse(generic in messages)
            }
        } finally {
            Locale.setDefault(saved)
        }
    }

    @Test fun speakerRoutineRunsOnlyForSpeakerOrSystemWithBluetoothAndNotifications() {
        assertTrue(
            SpotifyRoutine.shouldRequestSpeakerRoutine(
                enabled = true,
                output = AlarmAudioOutput.SPEAKER,
                routedElsewhere = true,
                bluetoothMedia = true,
                canNotify = true,
            ),
        )
        assertTrue(
            SpotifyRoutine.shouldRequestSpeakerRoutine(
                enabled = true,
                output = AlarmAudioOutput.SYSTEM,
                routedElsewhere = true,
                bluetoothMedia = true,
                canNotify = true,
            ),
        )
        assertFalse(
            SpotifyRoutine.shouldRequestSpeakerRoutine(
                enabled = false,
                output = AlarmAudioOutput.SPEAKER,
                routedElsewhere = true,
                bluetoothMedia = true,
                canNotify = true,
            ),
        )
        assertFalse(
            SpotifyRoutine.shouldRequestSpeakerRoutine(
                enabled = true,
                output = AlarmAudioOutput.BLUETOOTH,
                routedElsewhere = true,
                bluetoothMedia = true,
                canNotify = true,
            ),
        )
        assertFalse(
            SpotifyRoutine.shouldRequestSpeakerRoutine(
                enabled = true,
                output = AlarmAudioOutput.SPEAKER,
                routedElsewhere = false,
                bluetoothMedia = true,
                canNotify = true,
            ),
        )
        // Wired headphones cannot be disconnected by a Bluetooth routine.
        assertFalse(
            SpotifyRoutine.shouldRequestSpeakerRoutine(
                enabled = true,
                output = AlarmAudioOutput.SPEAKER,
                routedElsewhere = true,
                bluetoothMedia = false,
                canNotify = true,
            ),
        )
        assertFalse(
            SpotifyRoutine.shouldRequestSpeakerRoutine(
                enabled = true,
                output = AlarmAudioOutput.SPEAKER,
                routedElsewhere = true,
                bluetoothMedia = true,
                canNotify = false,
            ),
        )
    }

    @Test fun speakerRoutineOptionsDefaultOffAndPersist() {
        val prefs = MemoryPrefs()
        val store = OptionStore(prefs)
        val initial = store.read()
        assertFalse(initial.spotifySpeakerRoutine)
        assertTrue(initial.spotifyRestoreBluetooth)

        store.save(
            initial.copy(
                spotifySpeakerRoutine = true,
                spotifyRestoreBluetooth = false,
            ),
        )
        val saved = store.read()
        assertTrue(saved.spotifySpeakerRoutine)
        assertFalse(saved.spotifyRestoreBluetooth)
    }

    @Test fun bundledSamsungRoutineFilesAreValidV2Archives() {
        for (routine in SpotifyRoutine.RoutineFile.entries) {
            val file =
                listOf(
                        File("src/main/assets/${routine.asset}"),
                        File("app/src/main/assets/${routine.asset}"),
                    )
                    .first { it.isFile }
            ZipFile(file).use { zip ->
                val entry = zip.getEntry("routine_0")
                assertNotNull(routine.fileName, entry)
                val header = zip.getInputStream(entry).use { it.readNBytes(512) }
                val text = String(header, Charsets.UTF_8)
                assertTrue(routine.fileName, text.contains("\"version\":\"2.0\""))
            }
        }
    }
}
