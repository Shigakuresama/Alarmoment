package app.bridgealarm

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.ui.test.*
import androidx.core.content.edit
import org.junit.Assert.*
import org.junit.Test

/** Choosing Spotify as an alarm's sound. The test phones don't have it. */
class SpotifyPickerTest : ToolFlow() {
    private val song = "0123456789ABCDEFGHIJKL"
    private val list = "ABCDEFGHIJKL0123456789"

    private fun paste(text: String, button: String) {
        ui.runOnUiThread {
            ui.activity
                .getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("Copied", text))
        }
        choose(button)
    }

    private fun openSounds() {
        ui.onNode(hasText(tr("Default · ", "Por defecto · "), substring = true) and hasClickAction())
            .performScrollTo()
            .performClick()
        ready(tr("Sounds", "Sonidos"))
        pick("Spotify")
    }

    private fun shows(text: String) =
        ui.onNodeWithText(text, substring = true).performScrollTo().assertIsDisplayed()

    @Test
    fun pastedLinksBecomeTheSoundOfAnAlarm() {
        val name = "Playlist morning"
        fun saved() = engine.data.value.alarms.singleOrNull { it.title == name }
        val use = hasText("Use sound") and hasClickAction()
        try {
            ui.onNodeWithContentDescription("Add alarm").performClick()
            fill("Label", name)
            openSounds()
            ui.onNode(use).assertIsNotEnabled()
            shows("Spotify is not on this phone.")

            paste("https://spotify.link/abcdef", "Paste link")
            shows("This short link doesn’t say what to play.")
            ui.onNode(use).assertIsNotEnabled()
            paste("Wake up", "Paste link")
            shows("Copy a link in Spotify first.")

            paste("Listen to this: https://open.spotify.com/track/$song?si=abc", "Paste link")
            ready("Song")
            ready("Spotify · Song")
            ui.onNodeWithText("open.spotify.com", substring = true).assertDoesNotExist()
            shows("Connect to the internet to see the Spotify preview.")
            ui.onNodeWithText("Copy a link in Spotify first.").assertDoesNotExist()
            paste("https://open.spotify.com/intl-es/playlist/$list", "Paste another link")
            ready("2 links")
            ready("Spotify · Playlist")
            ui.onNodeWithText("open.spotify.com", substring = true).assertDoesNotExist()
            shows("A different one plays each time.")
            ui.onNodeWithContentDescription("Remove · Song").performScrollTo().performClick()
            ready("Playlist")
            ui.onNodeWithText("Spotify · Song").assertDoesNotExist()
            paste("https://open.spotify.com/track/$song", "Paste another link")
            ready("2 links")
            ready("Spotify · Song")
            shot("spotify-links")
            ui.onNode(use).assertIsEnabled().performClick()
            ready("Sound · Spotify · 2 links")
            ui.onNode(hasText("Save") and isEnabled()).performClick()
            waitFor { saved()?.sound == "spotify:playlist:$list spotify:track:$song" }
        } finally {
            saved()?.let { engine.modify(it.id, true) }
            waitFor { saved() == null }
        }
    }

    @Test
    fun spanishSpotifySoundFitsLargeText() {
        val locale = AppLocale.selected(ui.activity)
        try {
            switchLocale("es")
            engine.prefs.edit { putLong(SpotifyPlayer.MISSED, 1) }
            act("Añadir alarma")
            openSounds()
            paste("https://spotify.link/abcdef", "Pegar enlace")
            shows("Este enlace corto no dice qué reproducir.")
            shot("spotify-es-short-link")
            paste("https://open.spotify.com/playlist/$list", "Pegar enlace")
            ready("Playlist")
            shows("Spotify no está en este teléfono.")
            shot("spotify-es-playlist")
            ui.onNode(hasText("Usar sonido") and hasClickAction()).assertIsDisplayed().assertIsEnabled()
        } finally {
            engine.prefs.edit { remove(SpotifyPlayer.MISSED) }
            switchLocale(locale)
        }
    }
}
