package app.bridgealarm

import app.bridgealarm.SpotifyWatch.Status
import app.bridgealarm.SpotifyWatch.Step
import org.junit.Assert.*
import org.junit.Test

class SpotifyWatchTest {
    private val start = 5_000_000L

    /** Looks every half second, as the player does. Times are seconds since the alarm started. */
    private inner class Scene(private val watch: SpotifyWatch = SpotifyWatch.start(start)) {
        private var next = 0
        val steps = mutableListOf<String>()
        val returns = mutableListOf<Double>()

        /** The challenge opened its [window] so many seconds after the alarm started. */
        fun until(seconds: Double, music: Boolean = false, front: Boolean = true, window: Double = 0.0) = apply {
            while (next / 2.0 < seconds) {
                val now = start + next * 500L
                val step = watch.next(now, music, front, start + (window * 1_000).toLong())
                if (step != Step.WAIT) steps += "$step ${next / 2.0}"
                if (watch.returnNow(now, front)) returns += next / 2.0
                next++
            }
        }
    }

    @Test fun musicReplacesNothingElse() {
        val scene = Scene().until(1.0, front = false).until(3.0).until(600.0, music = true)
        assertEquals(listOf("OPEN 1.0", "MUSIC 3.0"), scene.steps)
    }

    @Test fun aSilentLinkIsPlayedAndThenReplaced() {
        val scene = Scene().until(600.0)
        assertEquals(listOf("OPEN 0.0", "PLAY 3.5", "BACKUP 9.0"), scene.steps)
        assertEquals(emptyList<Double>(), scene.returns)
    }

    @Test fun playFiresBeforeTheChallengeReturns() {
        val scene = Scene().until(0.5).until(15.0, front = false)
        assertEquals(listOf("OPEN 0.0", "PLAY 3.5", "BACKUP 9.0"), scene.steps)
        assertEquals(listOf(5.0, 6.0, 7.0, 8.0), scene.returns)
    }

    @Test fun theAlarmScreenKnowsWhatRings() {
        val watch = SpotifyWatch.start(start)
        fun after(seconds: Int, music: Boolean): Status {
            watch.next(start + seconds * 1_000L, music, onScreen = true)
            return watch.status
        }
        assertEquals(Status.STARTING, watch.status)
        assertEquals(Status.STARTING, after(0, music = false))
        assertEquals(Status.BACKUP, after(9, music = false))
        assertEquals("A slow start", Status.MUSIC, after(12, music = true))
        assertEquals("While someone answers", Status.MUSIC, SpotifyWatch.resume(start).status)
    }

    @Test fun withoutTheChallengeTheBackupRings() {
        assertEquals(listOf("BACKUP 5.0"), Scene().until(60.0, front = false).until(600.0).steps)
    }

    @Test fun otherMusicStopsBeforeTheLinkOpens() {
        assertEquals(listOf("OPEN 2.0", "MUSIC 4.0"), Scene().until(2.0, true).until(4.0).until(9.0, true).steps)
        assertEquals("It never stops", listOf("BACKUP 4.5"), Scene().until(60.0, music = true).steps)
    }

    @Test fun aSlowStartStillTakesOver() {
        assertEquals("MUSIC 14.0", Scene().until(14.0).until(60.0, music = true).steps.last())
        // Much later, it is something else.
        assertEquals("BACKUP 9.0", Scene().until(21.0).until(60.0, music = true).steps.last())
    }

    @Test fun silenceBringsTheBackupAndMusicMayReturn() {
        val scene = Scene().until(2.0).until(30.0, true).until(33.0).until(60.0, true)
        assertEquals("A short gap", "MUSIC 2.0", scene.steps.last())
        scene.until(400.0).until(500.0, music = true)
        // Someone who pauses Spotify is not contradicted by pressing Play.
        assertEquals(listOf("OPEN 0.0", "MUSIC 2.0", "BACKUP 63.5", "MUSIC 400.0"), scene.steps)
    }

    @Test fun afterAnAnswerSpotifyGoesOn() {
        fun resumed() = Scene(SpotifyWatch.resume(start))
        assertEquals(emptyList<String>(), resumed().until(1.0).until(60.0, music = true).steps)
        assertEquals(listOf("PLAY 1.5"), resumed().until(3.0).until(60.0, music = true).steps)
        assertEquals(listOf("PLAY 1.5", "BACKUP 4.0"), resumed().until(60.0).steps)
        assertEquals("The challenge is never opened again", emptyList<Double>(), resumed().until(60.0, front = false).returns)
    }

    @Test fun theChallengeReturnsOnceMusicPlays() {
        val scene = Scene().until(0.5).until(2.0, front = false).until(2.5, music = true, front = false)
        assertEquals(listOf(2.0), scene.returns)
        scene.until(5.0, music = true)
        // Later, the person leaves the challenge.
        assertEquals(listOf(2.0), scene.until(60.0, music = true, front = false).returns)
    }

    @Test fun theChallengeReturnsWithoutMusicToo() {
        assertEquals(listOf(5.0), Scene().until(0.5).until(5.5, front = false).until(60.0).returns)
    }

    @Test fun neverFightsOverTheScreen() {
        val scene = Scene().until(0.5).until(600.0, front = false)
        assertEquals(listOf(5.0, 6.0, 7.0, 8.0), scene.returns)
        // Spotify that opens only after a while is not followed for ever either.
        assertEquals(emptyList<Double>(), Scene().until(15.5).until(60.0, front = false).returns)
    }

    @Test fun behindSpotifyAnOldWindowCouldNotComeBack() {
        val late = Scene().until(60.0, window = -4.5)
        assertEquals(listOf("BACKUP 0.0"), late.steps)
        assertEquals(emptyList<Double>(), late.until(90.0, front = false).returns)
        assertEquals("Other music plays first", listOf("BACKUP 1.0"), Scene().until(60.0, music = true, window = -3.5).steps)
        // The last moment for a return is still within Android's ten seconds.
        val scene = Scene().until(0.5, window = -4.0).until(5.5, front = false)
        assertEquals(listOf("OPEN 0.0", "PLAY 3.5"), scene.steps)
        assertEquals(listOf(5.0), scene.returns)
    }

    @Test fun recordsBackupCauseAndClearsItWhenMusicPlays() {
        val noScreen = SpotifyWatch.start(start)
        assertEquals(Step.BACKUP, noScreen.next(start + SpotifyWatch.READY_MS, music = false, onScreen = false))
        assertEquals(SpotifyWatch.BackupCause.NO_SCREEN, noScreen.backupCause)

        val musicDidNotStop = SpotifyWatch.start(start)
        assertEquals(
            Step.BACKUP,
            musicDidNotStop.next(start + SpotifyWatch.READY_MS, music = true, onScreen = true, window = start + 2_000L),
        )
        assertEquals(SpotifyWatch.BackupCause.SILENT, musicDidNotStop.backupCause)

        val oldWindow = SpotifyWatch.start(start)
        assertEquals(
            Step.BACKUP,
            oldWindow.next(start, music = false, onScreen = true, window = start - SpotifyWatch.WINDOW_MS - 1L),
        )
        assertEquals(SpotifyWatch.BackupCause.OLD_WINDOW, oldWindow.backupCause)

        val silent = SpotifyWatch.start(start)
        assertEquals(Step.OPEN, silent.next(start, music = false, onScreen = true))
        assertEquals(Step.BACKUP, silent.next(start + SpotifyWatch.START_MS, music = false, onScreen = true))
        assertEquals(SpotifyWatch.BackupCause.SILENT, silent.backupCause)
        assertEquals(Step.MUSIC, silent.next(start + SpotifyWatch.START_MS + 500L, music = true, onScreen = true))
        assertNull(silent.backupCause)
    }

    @Test fun knowsWhenSpotifyIsStillOnItsWay() {
        val watch = SpotifyWatch.start(start)
        assertFalse(watch.leaving)
        watch.next(start, music = false, onScreen = true)
        assertTrue(watch.leaving)
        assertFalse(watch.returnNow(start, onScreen = true))
        assertTrue(watch.leaving)
        assertFalse(watch.returnNow(start + 500L, onScreen = false))
        assertFalse("It is in front", watch.leaving)
        assertFalse(SpotifyWatch.resume(start).leaving)
    }

    @Test fun aStartedAnswerIsNotCovered() {
        val watch = SpotifyWatch.start(start)
        watch.failed()
        assertEquals(emptyList<String>(), Scene(watch).until(60.0).until(90.0, music = true).steps)
        assertTrue(watch.onBackup)
    }

    @Test fun nothingToWaitForWhenTheLinkFails() {
        val watch = SpotifyWatch.start(start)
        assertEquals(Step.OPEN, watch.next(start, music = false, onScreen = true))
        assertTrue(watch.askedSpotify)
        assertEquals(start + SpotifyWatch.LATE_MS, watch.mayStartUntil)
        watch.failed()
        assertFalse(watch.askedSpotify)
        assertTrue(watch.onBackup)
        assertEquals(0L, watch.mayStartUntil)
        assertEquals(Step.WAIT, watch.next(start + 1_000L, music = true, onScreen = true))
        assertFalse(watch.returnNow(start + 5_000L, onScreen = false))
    }
}
