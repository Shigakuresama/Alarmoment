package app.bridgealarm

import android.media.AudioAttributes
import android.media.AudioManager
import androidx.compose.ui.test.*
import androidx.core.content.edit
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioOutputSettingsTest : ToolFlow() {
    @Test
    fun outputSurvivesRecreationInEnglishAndSpanish() {
        val locale = AppLocale.selected(ui.activity)
        val prefs = engine.prefs
        val original = prefs.getString("audioOutput", null)
        try {
            if (BridgeLanguage.spanish) switchLocale("en")
            prefs.edit { remove("audioOutput") }
            openTool("Sound & snooze")
            ready("Alarm output")
            skipGuide()
            reveal(hasText("Default"))
            ui.onNodeWithText("Default").assertIsSelected()
            reveal(hasText("Speaker"))
            reveal(hasText("Bluetooth"))

            choose("Speaker")
            ui.waitForIdle()
            assertEquals(AlarmAudioOutput.SPEAKER, engine.options.read().audioOutput)
            ui.activityRule.scenario.recreate()
            ready("Alarm output")
            reveal(hasText("Speaker"))
            ui.onNodeWithText("Speaker").assertIsSelected()

            choose("Bluetooth")
            ui.waitForIdle()
            assertEquals(AlarmAudioOutput.BLUETOOTH, engine.options.read().audioOutput)
            ui.activityRule.scenario.recreate()
            ready("Alarm output")
            reveal(hasText("Bluetooth"))
            ui.onNodeWithText("Bluetooth").assertIsSelected()
            reveal(hasText("Bluetooth uses media volume", substring = true))
            reveal(hasText("No Bluetooth audio connected — will use phone speaker"))
            shot("audio-output-en")

            // The isolated emulator has no Bluetooth devices. Check Android's actual stream.
            val audio = ui.activity.getSystemService(AudioManager::class.java)
            fun alarmPlaying() =
                audio.activePlaybackConfigurations.any {
                    it.audioAttributes.usage == AudioAttributes.USAGE_ALARM
                }
            waitFor { !alarmPlaying() }
            ui.onNodeWithContentDescription("Preview sound").performScrollTo().performClick()
            waitFor { alarmPlaying() }
            ui.onNodeWithContentDescription("Stop preview").performClick()
            waitFor { !alarmPlaying() }

            switchLocale("es")
            ready("Salida de audio de la alarma")
            reveal(hasText("Predeterminado"))
            reveal(hasText("Altavoz"))
            reveal(hasText("Bluetooth"))
            ui.onNodeWithText("Bluetooth").assertIsSelected()
            reveal(hasText("Bluetooth usa el volumen multimedia", substring = true))
            reveal(hasText("Sin audio Bluetooth conectado — se usará el altavoz del teléfono"))
            shot("audio-output-es")
        } finally {
            prefs.edit { putString("audioOutput", original) }
            if (AppLocale.selected(ui.activity) != locale) switchLocale(locale)
        }
    }
}
