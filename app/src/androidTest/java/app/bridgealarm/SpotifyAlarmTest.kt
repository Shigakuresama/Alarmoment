package app.bridgealarm

import android.media.AudioManager
import androidx.core.content.edit
import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Test

/**
 * Real alarms with Spotify as their sound, on a phone that sleeps. A small music app in the test
 * package, MusicApp, stands in for Spotify. Android lets an app under test open screens at any time,
 * so this shows what Alarmoment does and not what a locked phone allows.
 */
class SpotifyAlarmTest : AlarmPhone() {
    private val title = "Morning walk"

    private fun link(behavior: String) = "spotify:playlist:" + behavior.padEnd(22, '0')

    private fun spotifyRings() = songs() == 1 && players() == 0

    private fun backupRings() = songs() == 0 && players() == 1

    private fun says(text: String) = liveNode { it.text?.toString() == text } != null

    /**
     * Rings with a link that the stand-in treats by its [behavior], and answers after [check]. The
     * music has to end with the alarm, and leave the phone as loud as before.
     */
    private fun ring(behavior: String, spotify: String = instrumentation.context.packageName, check: () -> Unit) {
        check(app.full() && manager.areNotificationsEnabled())
        val media = AudioManager.STREAM_MUSIC
        val levels = listOf(AudioManager.STREAM_ALARM, media).associateWith(audio::getStreamVolume)
        val saved = engine.options.read()
        val db = Store.open(app.createDeviceProtectedStorageContext())
        val dao = db.records()
        try {
            check(songs() == 0)
            check(
                dao.alarms().none {
                    it.state == State.RINGING ||
                        it.active && it.fire < System.currentTimeMillis() + 120_000
                },
            )
            engine.prefs.edit(commit = true) {
                putString("debugSpotify", spotify)
                remove(SpotifyPlayer.MISSED)
            }
            engine.options.save(saved.copy(quiet = true, fadeSeconds = 0))
            audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) - 2, 0)
            audio.setStreamVolume(media, 2, 0)
            sleepBeforeScheduling()
            val at = System.currentTimeMillis() + 8000L
            dao.put(
                Alarm(id, title, at, Task.PHRASE, phrase = title, clock = "08:00", sound = link(behavior)),
            )
            engine.refresh()
            waitFor(6500) { row()?.state == State.ARMED }
            confirmSleepingAfterScheduling()
            waitFor(25_000) { row()?.state == State.RINGING }
            check()
            waitFor { liveNode { it.isEditable } != null }
            enterAnswer(title)
            waitFor(16_000, { "state=${row()?.state}, alarm=${players()}, music=${songs()}" }) {
                row()?.state == State.DONE && players() == 0 && songs() == 0 && !challengeVisible()
            }
            waitFor { audio.getStreamVolume(media) == 2 }
            assertFalse(engine.prefs.contains("mediaBeforeSpotify"))
        } catch (failure: Throwable) {
            runCatching { captureScreen("failed-spotify-$behavior") }
            throw failure
        } finally {
            if (row()?.state == State.RINGING) engine.complete(id)
            if (row()?.active == true) engine.enabled(id, false)
            engine.options.save(saved)
            shell("input keyevent 224")
            shell("wm dismiss-keyguard")
            waitFor { row()?.state != State.RINGING && row()?.active != true && players() == 0 }
            dao.get(id)?.let(dao::remove)
            engine.load()
            db.close()
            waitFor { songs() == 0 }
            engine.prefs.edit(commit = true) {
                remove("debugSpotify")
                remove("lastSpotify")
                remove(SpotifyPlayer.MISSED)
            }
            levels.forEach { (stream, level) -> audio.setStreamVolume(stream, level, 0) }
        }
    }

    @Test
    fun spotifyPlaysBehindTheChallengeAndWaitsWhileSomeoneAnswers() = ring("plays") {
        // The link opens in front, and the challenge comes back once its music plays.
        waitForRingingWindow(30_000, ::spotifyRings)
        val alarm = AudioManager.STREAM_ALARM
        val loud = audio.getStreamVolume(alarm).toFloat() / audio.getStreamMaxVolume(alarm)
        val media = AudioManager.STREAM_MUSIC
        assertEquals((audio.getStreamMaxVolume(media) * loud).roundToInt(), audio.getStreamVolume(media))
        waitFor { says("Sound: Spotify") }
        captureScreen("spotify-alarm")
        shell("wm dismiss-keyguard")
        waitForRingingWindow(heard = ::spotifyRings)

        enterAnswer("M")
        waitFor { engine.audio.pausedFor(id) && songs() == 0 }
        // Longer than the silence that brings the backup sound while nobody answers.
        Thread.sleep(SpotifyWatch.GAP_MS + 1500)
        assertTrue(engine.audio.pausedFor(id))
        assertEquals("Quiet while someone answers", 0, songs() + players())

        shell("input keyevent 3")
        waitFor { !challengeVisible() }
        waitFor(8000, { "alarm=${players()}, music=${songs()}" }, ::spotifyRings)
        // The person left, so neither Spotify nor the challenge may take the screen now.
        Thread.sleep(SpotifyWatch.RETURN_MS)
        assertFalse(challengeVisible())
        assertTrue(spotifyRings())
        assertNotEquals(instrumentation.context.packageName, frontPackage())
        shell("am start -W -n ${app.packageName}/app.bridgealarm.MainActivity")
        waitForRingingWindow(heard = ::spotifyRings)
        assertFalse(engine.prefs.contains(SpotifyPlayer.MISSED))
    }

    private fun frontPackage() = instrumentation.uiAutomation.rootInActiveWindow?.packageName

    @Test
    fun thePlayButtonStartsWhatTheLinkOnlyOpened() = ring("button") {
        waitForRingingWindow(35_000, ::spotifyRings)
        assertFalse(engine.prefs.contains(SpotifyPlayer.MISSED))
    }

    @Test
    fun theBackupSoundRingsWhileSpotifyStaysSilent() = ring("silent") {
        waitFor(20_000) { says("Opening Spotify…") }
        waitForRingingWindow(35_000, ::backupRings)
        waitFor { says("Spotify is silent · Backup sound") }
        captureScreen("spotify-backup")
        assertTrue(engine.prefs.contains(SpotifyPlayer.MISSED))
    }

    @Test
    fun withoutSpotifyTheBackupSoundRingsAtOnce() = ring("plays", "com.example.missing") {
        waitFor(SpotifyWatch.PRESS_MS) { players() == 1 }
        waitForRingingWindow(20_000, ::backupRings)
        assertEquals("Nothing to make louder", 2, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
    }

    /** Up to 0.5.14, the link opened after the alarm. An update moves it to the alarm once. */
    @Test
    fun linksFromAfterTheAlarmBecomeItsSound() {
        val db = Store.open(app.createDeviceProtectedStorageContext())
        val dao = db.records()
        val old = """{"v":1,"links":["${link("plays")}","${link("button")}"],"random":true,"speak":true}"""
        val paused = Alarm(id, title, 0, Task.MATH, clock = "08:00", state = State.PAUSED, after = old)
        try {
            dao.put(paused)
            engine.prefs.edit(commit = true) { remove(SPOTIFY_MOVED) }
            engine.refresh()
            waitFor { row()?.sound == link("plays") + " " + link("button") }
            assertEquals(AfterActions(speak = true), AfterActions.read(row()!!.after))
            assertTrue(engine.prefs.getBoolean(SPOTIFY_MOVED, false))
        } finally {
            dao.get(id)?.let(dao::remove)
            engine.load()
            db.close()
        }
    }
}
