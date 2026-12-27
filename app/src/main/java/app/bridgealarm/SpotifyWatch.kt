package app.bridgealarm

/**
 * What to do next while Spotify is the alarm sound. Nobody tells Alarmoment whether a link plays, so
 * it can only look at whether the phone plays music. Times are milliseconds since the phone started.
 */
internal class SpotifyWatch private constructor(private var phase: Phase, private var since: Long) {
    private enum class Phase {
        /** Waiting for the challenge to be in front and for other music to stop. */
        BEFORE,
        OPENING,
        PLAYING,
        BACKUP,
    }

    enum class Step {
        WAIT,
        OPEN,
        /** Press Play in Spotify. The link was opened, or its music was paused, and nothing plays. */
        PLAY,
        MUSIC,
        BACKUP,
    }

    /** What the alarm screen says about the sound. */
    enum class Status {
        STARTING,
        MUSIC,
        BACKUP,
    }

    enum class BackupCause {
        NO_SCREEN,
        OLD_WINDOW,
        SILENT,
    }

    var backupCause: BackupCause? = null
        private set

    private var opened = 0L
    private var pressAt = PRESS_MS
    private var pressed = false
    private var lateUntil = 0L

    private var covered = false
    private var settled = false
    private var returned = 0L
    private var returns = 0

    val askedSpotify
        get() = phase == Phase.OPENING || phase == Phase.PLAYING || lateUntil > 0L

    val onBackup
        get() = phase == Phase.BACKUP

    /** Whether the link was opened and Spotify is not in front yet. */
    val leaving
        get() = phase == Phase.OPENING && !covered

    val status
        get() =
            when (phase) {
                Phase.BEFORE,
                Phase.OPENING -> Status.STARTING
                Phase.PLAYING -> Status.MUSIC
                Phase.BACKUP -> Status.BACKUP
            }

    /** Until when the link that was opened can still start. 0 when it did, or was never opened. */
    val mayStartUntil
        get() = if (opened == 0L || phase == Phase.PLAYING) 0L else opened + LATE_MS

    /** [window] is when the challenge opened its window. */
    fun next(now: Long, music: Boolean, onScreen: Boolean, window: Long = now): Step {
        when (phase) {
            Phase.BEFORE ->
                if (onScreen && now - window > WINDOW_MS)
                    return backup(0L, BackupCause.OLD_WINDOW)
                else if (onScreen && !music) {
                    phase = Phase.OPENING
                    since = now
                    opened = now
                    return Step.OPEN
                } else if (now - since >= READY_MS)
                    return backup(0L, if (onScreen) BackupCause.SILENT else BackupCause.NO_SCREEN)
            Phase.OPENING ->
                if (music) return playing(now)
                else if (now - since >= START_MS)
                    return backup(opened + LATE_MS, BackupCause.SILENT)
            // Music that played before is welcome whenever it returns, such as after a call.
            Phase.PLAYING ->
                if (music) since = now
                else if (now - since >= GAP_MS)
                    return backup(Long.MAX_VALUE, BackupCause.SILENT)
            // So is a slow start. Much later, it is something else that the person plays.
            Phase.BACKUP -> return if (music && now < lateUntil) playing(now) else Step.WAIT
        }
        if (askedSpotify && !music && !pressed && now - since >= pressAt) {
            pressed = true
            return Step.PLAY
        }
        return Step.WAIT
    }

    private fun playing(now: Long): Step {
        phase = Phase.PLAYING
        since = now
        backupCause = null
        // A pause that someone chose is not undone. It only brings the backup sound.
        pressed = true
        return Step.MUSIC
    }

    private fun backup(until: Long, cause: BackupCause): Step {
        phase = Phase.BACKUP
        lateUntil = until
        backupCause = cause
        return Step.BACKUP
    }

    /** The link did not open, or no longer should, so there is nothing to wait for. */
    fun failed() {
        phase = Phase.BACKUP
        lateUntil = 0L
        opened = 0L
        backupCause = null
    }

    /**
     * Whether the challenge should come back in front of Spotify now. Only once: when the person
     * leaves the challenge later, this never brings it back.
     */
    fun returnNow(now: Long, onScreen: Boolean): Boolean {
        if (opened == 0L || settled) return false
        if (onScreen) {
            settled = covered
            return false
        }
        covered = true
        if (now - opened >= RETURN_UNTIL_MS || returns == RETURNS) {
            settled = true
            return false
        }
        // Leave Spotify in front until it plays, because some phones only start music there.
        if (phase == Phase.OPENING && now - opened < RETURN_MS) return false
        if (returns > 0 && now - returned < RETURN_AGAIN_MS) return false
        returned = now
        returns++
        return true
    }

    companion object {
        /** The challenge can take a moment to open on a slow phone. */
        const val READY_MS = 5_000L
        /** Without music by then, the backup sound rings. */
        const val START_MS = 9_000L
        /** A song can end or load. A longer silence means that nothing rings. */
        const val GAP_MS = 4_000L
        const val PRESS_MS = 3_500L
        private const val RESUME_PRESS_MS = 1_500L
        const val LATE_MS = 20_000L
        const val RETURN_MS = 5_000L
        const val RETURN_AGAIN_MS = 1_000L
        /**
         * Android lets an app cover another one only in the first ten seconds of a new window. From
         * an older one, such as for the next alarm in a row, the challenge would stay behind Spotify.
         */
        const val WINDOW_MS = 10_000L - RETURN_MS - RETURN_AGAIN_MS
        const val RETURN_UNTIL_MS = 15_000L
        const val RETURNS = 4

        fun start(now: Long) = SpotifyWatch(Phase.BEFORE, now)

        /** Spotify was only quiet while the person answered, and may go on by itself. */
        fun resume(now: Long) =
            SpotifyWatch(Phase.PLAYING, now).apply { pressAt = RESUME_PRESS_MS }
    }
}
