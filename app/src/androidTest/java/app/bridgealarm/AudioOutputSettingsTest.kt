package app.bridgealarm

import android.media.AudioAttributes
import android.media.AudioManager
import androidx.compose.ui.test.*
import androidx.core.content.edit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
            reveal(hasText("System"))
            ui.onNodeWithText("System").assertIsSelected()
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
            reveal(hasText("Sistema"))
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

    @Test
    fun spotifySpeakerRoutineToggleAndAlternativesWorkInEnglishAndSpanish() {
        val locale = AppLocale.selected(ui.activity)
        val prefs = engine.prefs
        val originalOutput = prefs.getString("audioOutput", null)
        val originalRoutine = prefs.contains("spotifySpeakerRoutine")
        val originalRoutineVal = prefs.getBoolean("spotifySpeakerRoutine", false)
        val originalRestore = prefs.contains("spotifyRestoreBluetooth")
        val originalRestoreVal = prefs.getBoolean("spotifyRestoreBluetooth", true)
        try {
            val speakerUri =
                SpotifyRoutine.routineUri(ui.activity, SpotifyRoutine.RoutineFile.SPEAKER)
            val bluetoothUri =
                SpotifyRoutine.routineUri(ui.activity, SpotifyRoutine.RoutineFile.BLUETOOTH)
            assertEquals(
                "content://${ui.activity.packageName}.files/routines/Alarmoment-Speaker.rtn",
                speakerUri.toString(),
            )
            assertEquals(
                "content://${ui.activity.packageName}.files/routines/Alarmoment-Bluetooth.rtn",
                bluetoothUri.toString(),
            )

            if (BridgeLanguage.spanish) switchLocale("en")
            prefs.edit {
                putString("audioOutput", AlarmAudioOutput.SPEAKER.name)
                remove("spotifySpeakerRoutine")
                remove("spotifyRestoreBluetooth")
            }
            openTool("Sound & snooze")
            ready("Alarm output")
            skipGuide()
            reveal(hasText("Spotify on speaker with Bluetooth"))
            choose("Spotify on speaker with Bluetooth")
            reveal(hasText("Samsung phones (Modes and Routines)"))
            reveal(hasText("work only in Samsung Modes and Routines", substring = true))
            reveal(hasText("Other Android phones"))
            reveal(hasText("Tasker or MacroDroid", substring = true))

            choose("Notify routine before Spotify")
            ui.waitForIdle()
            assertTrue(engine.options.read().spotifySpeakerRoutine)
            ui.activityRule.scenario.recreate()
            ready("Alarm output")
            reveal(hasText("Spotify on speaker with Bluetooth"))
            // rememberSaveable keeps the section open across recreation.
            reveal(hasText("Notify to turn Bluetooth back on after"))
            choose("Test speaker signal")
            reveal(hasText("Sent silent “Alarmoment Speaker” notification."))
            shot("audio-output-routine-en")

            switchLocale("es")
            ready("Salida de audio de la alarma")
            reveal(hasText("Spotify en altavoz con Bluetooth"))
            reveal(hasText("Teléfonos Samsung (Modos y Rutinas)"))
            reveal(hasText("funcionan solo en Modos y Rutinas de Samsung", substring = true))
            reveal(hasText("Otros teléfonos Android"))
            reveal(hasText("Tasker o MacroDroid", substring = true))
            shot("audio-output-routine-es")
        } finally {
            prefs.edit {
                if (originalOutput == null) remove("audioOutput")
                else putString("audioOutput", originalOutput)
                if (!originalRoutine) remove("spotifySpeakerRoutine")
                else putBoolean("spotifySpeakerRoutine", originalRoutineVal)
                if (!originalRestore) remove("spotifyRestoreBluetooth")
                else putBoolean("spotifyRestoreBluetooth", originalRestoreVal)
            }
            assertFalse(prefs.getString("audioOutput", null) == null && originalOutput != null)
            if (AppLocale.selected(ui.activity) != locale) switchLocale(locale)
        }
    }
}
