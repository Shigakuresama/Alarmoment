package app.bridgealarm

import android.app.NotificationManager
import android.media.AudioDeviceInfo
import java.util.Locale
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
}
