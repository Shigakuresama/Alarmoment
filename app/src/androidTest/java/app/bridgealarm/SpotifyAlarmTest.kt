package app.bridgealarm

import android.media.AudioManager
import android.os.SystemClock
import androidx.core.content.edit
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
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

    /** The alarm of this test, and the [next] ones right after it. */
    private fun rows() = engine.data.value.alarms.filter { it.id.startsWith(id) }

    /**
     * Rings with a link that the stand-in treats by its [behavior], and answers after [check]. The
     * music has to end with the alarm, and leave the phone as loud as before.
     */
    private fun ring(
        behavior: String,
        spotify: String = instrumentation.context.packageName,
        next: List<String> = emptyList(),
        strict: Boolean = false,
        afterStopWaitMs: Long = 0L,
        check: () -> Unit,
    ) {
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
                remove(SpotifyPlayer.MISSED_REASON)
            }
            engine.options.save(saved.copy(quiet = true, fadeSeconds = 0))
            audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) - 2, 0)
            audio.setStreamVolume(media, 2, 0)
            sleepBeforeScheduling()
            val at = System.currentTimeMillis() + 8000L
            for ((i, link) in (listOf(behavior) + next).map(::link).withIndex())
                dao.put(
                    Alarm(
                        if (i == 0) id else "$id-$i",
                        title,
                        at + i,
                        Task.PHRASE,
                        phrase = title,
                        clock = "08:00",
                        sound = link,
                        strictAccountability = strict,
                    ),
                )
            engine.refresh()
            waitFor(6500) { rows().size == 1 + next.size && rows().all { it.state == State.ARMED } }
            confirmSleepingAfterScheduling()
            waitFor(25_000) { row()?.state == State.RINGING }
            check()
            waitFor { liveNode { it.isEditable } != null }
            enterAnswer(title)
            waitFor(16_000, { "states=${rows().map { it.state }}, alarm=${players()}, music=${songs()}" }) {
                rows().all { it.state == State.DONE } && players() == 0 && songs() == 0 && !challengeVisible()
            }
            if (afterStopWaitMs > 0L) {
                Thread.sleep(afterStopWaitMs)
                assertEquals("Spotify resumed after alarm completed", 0, songs())
            }
            waitFor { audio.getStreamVolume(media) == 2 }
            assertFalse(engine.prefs.contains("mediaBeforeSpotify"))
        } catch (failure: Throwable) {
            runCatching { captureScreen("failed-spotify-$behavior") }
            throw failure
        } finally {
            for (row in rows()) {
                if (row.state == State.RINGING) engine.complete(row.id)
                if (row.active) engine.enabled(row.id, false)
            }
            engine.options.save(saved)
            shell("input keyevent 224")
            shell("wm dismiss-keyguard")
            waitFor { rows().none { it.state == State.RINGING || it.active } && players() == 0 }
            rows().forEach(dao::remove)
            engine.load()
            db.close()
            waitFor { songs() == 0 }
            engine.prefs.edit(commit = true) {
                remove("debugSpotify")
                remove("lastSpotify")
                remove(SpotifyPlayer.MISSED)
                remove(SpotifyPlayer.MISSED_REASON)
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

    /** Someone can tap the answer in the moment before Spotify covers it. */
    private fun tapWhileSpotifyOpens() {
        waitFor(20_000) { RingActivity.leaveAllowedUntil > SystemClock.elapsedRealtime() }
        instrumentation.runOnMainSync {
            val shown = listOf(Stage.RESUMED, Stage.PAUSED)
                .flatMap(ActivityLifecycleMonitorRegistry.getInstance()::getActivitiesInStage)
            if (shown.any { it is RingActivity }) engine.audio.interact(id)
        }
    }

    @Test
    fun completedAlarmKeepsSpotifyStoppedAfterFocusReturns() = ring("plays", afterStopWaitMs = 3_500L) {
        waitForRingingWindow(30_000, ::spotifyRings)
        enterAnswer("M")
        waitFor { engine.audio.pausedFor(id) && songs() == 0 }
    }

    @Test
    fun stubbornPlayerStaysStoppedAfterAlarmCompletes() = ring("resumes", afterStopWaitMs = 3_500L) {
        waitForRingingWindow(30_000, ::spotifyRings)
        enterAnswer("M")
        waitFor { engine.audio.pausedFor(id) && songs() == 0 }
    }

    @Test
    fun thePlayButtonStartsWhatTheLinkOnlyOpened() = ring("button") {
        tapWhileSpotifyOpens()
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
        assertEquals(SpotifyPlayer.MissReason.SILENT, SpotifyPlayer.lastMissReason(engine.prefs))
    }

    /**
     * Android refuses to bring an older window back over Spotify. So the next alarm goes on with the
     * same music, and one with another link rings with the backup sound.
     */
    @Test
    fun theNextAlarmsInARowKeepTheChallengeInFront() = ring("plays", next = listOf("plays", "button")) {
        fun ringing() = rows().filter { it.state == State.RINGING }.minByOrNull { it.fire }?.id
        waitForRingingWindow(30_000, ::spotifyRings)
        waitFor { SystemClock.elapsedRealtime() - RingActivity.openedAt > SpotifyWatch.WINDOW_MS }
        val shown = RingActivity.resumedAt
        enterAnswer(title)
        waitFor(8000, { "${ringing()}, alarm=${players()}, music=${songs()}" }) {
            ringing() == "$id-1" && spotifyRings() && says("Sound: Spotify")
        }
        waitFor { liveNode { it.isEditable && it.text?.toString() != title } != null }
        enterAnswer(title)
        waitFor(8000, { "${ringing()}, alarm=${players()}, music=${songs()}" }) {
            ringing() == "$id-2" && backupRings() && says("Spotify is silent · Backup sound")
        }
        Thread.sleep(SpotifyWatch.RETURN_MS)
        assertTrue(backupRings() && challengeVisible())
        assertEquals("Spotify opened again", shown, RingActivity.resumedAt)
        waitFor { liveNode { it.isEditable && it.text?.toString() != title } != null }
    }

    /** Opening Spotify is no way out of a strict alarm. */
    @Test
    fun aStrictAlarmStaysOnceTheChallengeIsBack() = ring("plays", strict = true) {
        waitForRingingWindow(30_000, ::spotifyRings)
        shell("wm dismiss-keyguard")
        waitFor { challengeVisible() }
        // The alarm's own return from Spotify is over once it has seen the challenge in front.
        Thread.sleep(1_000L)
        val shown = RingActivity.resumedAt
        shell("input keyevent 3")
        waitFor(6000) { RingActivity.resumedAt > shown && challengeVisible() }
    }

    @Test
    fun withoutSpotifyTheBackupSoundRingsAtOnce() = ring("plays", "com.example.missing") {
        waitFor(SpotifyWatch.PRESS_MS) { players() == 1 }
        waitForRingingWindow(20_000, ::backupRings)
        assertEquals("Nothing to make louder", 2, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertEquals(SpotifyPlayer.MissReason.NOT_INSTALLED, SpotifyPlayer.lastMissReason(engine.prefs))
    }

    /** Once someone answers, a link that is not open yet stays closed, also when the alarm goes on. */
    @Test
    fun aStartedAnswerIsNeverCovered() {
        val player = SpotifyPlayer(app)
        val rang = mutableListOf<String>()
        val ringer =
            object : SpotifyPlayer.Ringer {
                override fun music() {
                    rang += "music"
                }

                override fun backup() {
                    rang += "backup"
                }
            }
        fun ring() = player.ring(id, link("plays"), null, AlarmAudioOutput.SYSTEM, ringer)
        engine.prefs.edit(commit = true) { putString("debugSpotify", instrumentation.context.packageName) }
        try {
            instrumentation.runOnMainSync {
                ring()
                assertEquals(SpotifyWatch.Status.STARTING, player.status.value)
                player.pause()
                ring()
                assertEquals(SpotifyWatch.Status.BACKUP, player.status.value)
            }
            assertEquals(listOf("backup"), rang)
        } finally {
            instrumentation.runOnMainSync(player::stop)
            engine.prefs.edit(commit = true) { remove("debugSpotify") }
        }
    }

    /** The speaker's volume has to wait for headphones to go. By then, someone may have changed it. */
    @Test
    fun aLateVolumeReturnRespectsANewerChoice() {
        val media = AudioManager.STREAM_MUSIC
        val saved = audio.getStreamVolume(media)
        fun after(volume: Int): Int {
            engine.prefs.edit(commit = true) {
                putInt("mediaBeforeSpotify", 2)
                putInt("mediaForSpotify", 9)
            }
            audio.setStreamVolume(media, volume, 0)
            engine.refresh()
            waitFor { !engine.prefs.contains("mediaBeforeSpotify") }
            return audio.getStreamVolume(media)
        }
        try {
            assertEquals("As the alarm left it", 2, after(9))
            assertEquals("Chosen since", 5, after(5))
        } finally {
            audio.setStreamVolume(media, saved, 0)
        }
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
