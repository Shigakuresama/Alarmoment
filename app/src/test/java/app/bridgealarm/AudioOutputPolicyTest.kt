package app.bridgealarm

import android.media.AudioAttributes.USAGE_ALARM
import android.media.AudioAttributes.USAGE_MEDIA
import android.media.AudioDeviceInfo.*
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioOutputPolicyTest {
    private val speaker = TYPE_BUILTIN_SPEAKER

    @Test
    fun defaultAndSpeakerStayOnAlarmVolumeWithOrWithoutBluetooth() {
        for (outputs in
            listOf(emptyList(), listOf(speaker), listOf(speaker, TYPE_BLUETOOTH_A2DP))) {
            assertEquals(
                AudioRoutePlan(USAGE_ALARM, null, false),
                AudioOutputPolicy.resolve(AlarmAudioOutput.SYSTEM, outputs),
            )
            assertEquals(
                AudioRoutePlan(USAGE_ALARM, speaker, false),
                AudioOutputPolicy.resolve(AlarmAudioOutput.SPEAKER, outputs),
            )
        }
    }

    @Test
    fun bluetoothUsesMediaVolumeAndPrefersMediaProfilesRegardlessOfDeviceOrder() {
        val priority =
            listOf(
                TYPE_BLUETOOTH_A2DP,
                TYPE_BLE_HEADSET,
                TYPE_BLE_SPEAKER,
                TYPE_HEARING_AID,
            )
        for ((index, type) in priority.withIndex()) {
            val outputs = listOf(speaker, TYPE_WIRED_HEADSET) + priority.drop(index).reversed()
            assertEquals(
                AudioRoutePlan(USAGE_MEDIA, type, false),
                AudioOutputPolicy.resolve(AlarmAudioOutput.BLUETOOTH, outputs),
            )
        }
    }

    @Test
    fun noBluetoothFallsBackToSpeakerEvenWhenEnumerationFails() {
        for (outputs in
            listOf(
                emptyList(),
                listOf(speaker),
                listOf(TYPE_WIRED_HEADSET, TYPE_USB_DEVICE, TYPE_BLUETOOTH_SCO),
            )) {
            assertEquals(
                AudioRoutePlan(USAGE_ALARM, speaker, true),
                AudioOutputPolicy.resolve(AlarmAudioOutput.BLUETOOTH, outputs),
            )
        }
        assertEquals(
            AudioRoutePlan(USAGE_ALARM, speaker, true),
            AudioOutputPolicy.resolve(
                AlarmAudioOutput.BLUETOOTH,
                listOf(TYPE_BLUETOOTH_A2DP),
                mediaAudible = false,
            ),
        )
    }

    @Test
    fun outputSurvivesReloadAndMissingOrUnknownValuesUseSystem() {
        val prefs = MemoryPrefs()
        assertEquals(AlarmAudioOutput.SYSTEM, OptionStore(prefs).read().audioOutput)
        for (choice in AlarmAudioOutput.entries) {
            val options = WakeOptions(fadeSeconds = 30, audioOutput = choice)
            OptionStore(prefs).save(options)
            assertEquals(choice.name, prefs.getString("audioOutput", null))
            assertEquals(options, OptionStore(prefs).read())
        }
        prefs.edit().putString("audioOutput", "UNKNOWN").apply()
        assertEquals(AlarmAudioOutput.SYSTEM, OptionStore(prefs).read().audioOutput)
    }
}
