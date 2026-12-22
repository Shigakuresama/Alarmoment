package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class SoundReadinessTest {
    private val fine = SoundState(AlarmLevel(5, 7))

    @Test
    fun aHealthyPhoneHasNoRisks() {
        assertTrue(SoundReadiness.evaluate(fine).isEmpty())
        // Muted media doesn't matter unless the alarm plays through Bluetooth.
        assertTrue(SoundReadiness.evaluate(fine.copy(mediaAudible = false)).isEmpty())
        val speaker = fine.copy(mediaAudible = false, output = AlarmAudioOutput.SPEAKER)
        assertTrue(SoundReadiness.evaluate(speaker).isEmpty())
    }

    @Test
    fun totalSilenceNeverHidesAMutedVolume() {
        val state = fine.copy(alarm = AlarmLevel(0, 7), totalSilence = true)
        assertEquals(
            listOf(SoundRisk.TOTAL_SILENCE, SoundRisk.ALARM_VOLUME),
            SoundReadiness.evaluate(state),
        )
    }

    @Test
    fun bluetoothIsEitherAwayOrMuted() {
        val chosen = fine.copy(output = AlarmAudioOutput.BLUETOOTH)
        assertEquals(listOf(SoundRisk.BLUETOOTH_AWAY), SoundReadiness.evaluate(chosen))
        assertTrue(SoundReadiness.evaluate(chosen.copy(bluetooth = true)).isEmpty())
        assertEquals(
            listOf(SoundRisk.BLUETOOTH_MUTED),
            SoundReadiness.evaluate(chosen.copy(bluetooth = true, mediaAudible = false)),
        )
    }

    @Test
    fun theMostSeriousRiskComesFirst() {
        val worst = SoundState(AlarmLevel(0, 7), true, false, true, AlarmAudioOutput.BLUETOOTH)
        assertEquals(
            listOf(SoundRisk.TOTAL_SILENCE, SoundRisk.ALARM_VOLUME, SoundRisk.BLUETOOTH_AWAY),
            SoundReadiness.evaluate(worst),
        )
    }
}
