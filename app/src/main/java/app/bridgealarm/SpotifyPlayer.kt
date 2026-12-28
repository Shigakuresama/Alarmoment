package app.bridgealarm

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.core.content.edit
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Rings an alarm with Spotify's own app. It opens the link as a tap would, looks at whether the phone
 * plays music, and asks for the backup sound when it does not. One for the whole app, on the main
 * thread, so the next alarm always takes over from the last one.
 */
internal class SpotifyPlayer(private val app: Context) {
    /** The alarm that rings. */
    interface Ringer {
        fun music()

        fun backup()
    }

    enum class MissReason {
        DIRECT_BOOT,
        NOT_INSTALLED,
        MUTED_ALARM,
        IN_CALL,
        DND,
        OTHER_OUTPUT,
        MUTED_MEDIA,
        NO_SCREEN,
        OLD_WINDOW,
        OPEN_FAILED,
        LOCKED_SILENT,
        SILENT,
    }

    /** Null while no alarm rings with Spotify. */
    val status = MutableStateFlow<SpotifyWatch.Status?>(null)

    private val main = Handler(Looper.getMainLooper())
    private val audio = app.getSystemService(AudioManager::class.java)
    private val keyguard = app.getSystemService(KeyguardManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val wake by lazy {
        app.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Alarmoment:spotify")
            .apply { setReferenceCounted(false) }
    }
    private val prefs
        get() = app.engine().prefs

    private var ringer: Ringer? = null
    private var watch: SpotifyWatch? = null
    private var alarm = ""
    private var sound = ""
    private var ramp: AlarmRamp? = null
    private var began = 0L
    private var bluetooth = false
    private var speakerRoutine = false
    private var restoreBluetooth = false
    private var routineRequested = false
    private var waitingRoutine = false
    private var routineWaitUntil = 0L

    /** The alarm whose link was opened. It is never opened twice, over a half-typed answer. */
    private var asked = ""
    private var controls = false
    private var focus: AudioFocusRequest? = null
    private var focusGain = 0
    private var stopping = false

    /** Whether Spotify played for this alarm. */
    private var played = false

    /** Whether the phone had a secure lock when the link was opened. */
    private var openedLocked = false

    /** The media volume set here. 0 while it is not ours to change. */
    private var level = 0

    private val tick =
        object : Runnable {
            override fun run() {
                step()
                if (ringer != null && watch != null) main.postDelayed(this, TICK_MS)
            }
        }

    fun ring(
        alarm: String,
        sound: String,
        ramp: AlarmRamp?,
        output: AlarmAudioOutput,
        ringer: Ringer,
        speakerRoutine: Boolean = false,
        restoreBluetooth: Boolean = true,
    ) {
        main.removeCallbacksAndMessages(null)
        stopping = false
        waitingRoutine = false
        val now = SystemClock.elapsedRealtime()
        // The next alarm in a row with the same links goes on with what the last one started.
        val goesOn = watch != null && asked == this.alarm && this.sound == sound
        if (goesOn) asked = alarm
        val again = asked == alarm
        val before = watch.takeIf { goesOn || this.alarm == alarm }
        if (before == null && this.alarm != alarm) {
            played = false
            openedLocked = false
        }
        this.alarm = alarm
        this.sound = sound
        this.ramp = ramp
        this.ringer = ringer
        began = now
        bluetooth = output == AlarmAudioOutput.BLUETOOTH
        this.speakerRoutine = speakerRoutine
        this.restoreBluetooth = restoreBluetooth
        blocker()?.let { reason ->
            if (
                reason == MissReason.OTHER_OUTPUT &&
                    before == null &&
                    !again &&
                    SpotifyRoutine.shouldRequestSpeakerRoutine(
                        enabled = speakerRoutine,
                        output = output,
                        routedElsewhere = true,
                        bluetoothMedia = hasBluetoothMediaOutput(audio),
                        canNotify = SpotifyRoutine.canNotify(app),
                    ) &&
                    SpotifyRoutine.sendSignal(app, SpotifyRoutine.RoutineFile.SPEAKER)
            ) {
                routineRequested = true
                waitingRoutine = true
                routineWaitUntil = now + ROUTINE_WAIT_MS
                status.value = SpotifyWatch.Status.STARTING
                wake.acquire(ROUTINE_WAIT_MS + 5_000L)
                val poll =
                    object : Runnable {
                        override fun run() {
                            val active = this@SpotifyPlayer.ringer ?: return
                            if (!waitingRoutine) return
                            val nextBlocker = blocker()
                            val checkNow = SystemClock.elapsedRealtime()
                            when {
                                nextBlocker == null -> {
                                    waitingRoutine = false
                                    beginWatch(checkNow, again = false, before = null, ringer = active)
                                }
                                nextBlocker != MissReason.OTHER_OUTPUT -> {
                                    waitingRoutine = false
                                    watch = SpotifyWatch.start(checkNow).apply { failed() }
                                    missed(nextBlocker)
                                }
                                checkNow >= routineWaitUntil -> {
                                    waitingRoutine = false
                                    watch = SpotifyWatch.start(checkNow).apply { failed() }
                                    missed(MissReason.OTHER_OUTPUT)
                                }
                                else -> main.postDelayed(this, ROUTINE_POLL_MS)
                            }
                        }
                    }
                main.postDelayed(poll, ROUTINE_POLL_MS)
                return
            }
            watch = before ?: SpotifyWatch.start(now).apply { failed() }
            return missed(reason)
        }
        beginWatch(now, again, before, ringer)
    }

    private fun beginWatch(now: Long, again: Boolean, before: SpotifyWatch?, ringer: Ringer) {
        // This also stops what another app plays, so that music afterwards can only be Spotify's.
        if (again) releaseFocus() else takeFocus(AudioManager.AUDIOFOCUS_GAIN)
        watch =
            when {
                before?.onBackup == true -> before.also { ringer.backup() }
                // Someone tapped the answer in the moment before Spotify covered it.
                before?.leaving == true -> before
                again -> SpotifyWatch.resume(now)
                else -> SpotifyWatch.start(now)
            }
        tick.run()
    }

    /** Quiet while the person answers. [ring] lets Spotify go on. */
    fun pause(permanent: Boolean = false) {
        ringer = null
        main.removeCallbacksAndMessages(null)
        stopping = false
        val wasWaitingRoutine = waitingRoutine
        waitingRoutine = false
        if (wasWaitingRoutine && watch == null) {
            watch = SpotifyWatch.start(SystemClock.elapsedRealtime()).apply { failed() }
        }
        val watch = watch ?: return releaseWake()
        // A link that is not open by now would open over a started answer.
        if (watch.askedSpotify) {
            val gain =
                if (permanent) AudioManager.AUDIOFOCUS_GAIN
                else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
            keepQuiet(watch.mayStartUntil, gain)
        } else {
            watch.failed()
        }
        releaseWake()
    }

    /** Spotify pauses now, and also if it starts late. */
    private fun keepQuiet(until: Long, gain: Int) {
        val wasTransient = focusGain == AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
        val granted = takeFocus(gain)
        if (gain == AudioManager.AUDIOFOCUS_GAIN && (wasTransient || !granted))
            press(KeyEvent.KEYCODE_MEDIA_PAUSE, forceGlobal = true)
        val late =
            object : Runnable {
                override fun run() {
                    if (audio.isMusicActive) {
                        val lateGranted = takeFocus(gain)
                        if (!lateGranted && gain == AudioManager.AUDIOFOCUS_GAIN)
                            press(KeyEvent.KEYCODE_MEDIA_PAUSE)
                    }
                    if (SystemClock.elapsedRealtime() < until) main.postDelayed(this, TICK_MS)
                }
            }
        main.postDelayed(late, TICK_MS)
    }

    /** The alarm is over, or another one rings. */
    fun stop() {
        ringer = null
        waitingRoutine = false
        val last = watch
        if (last == null && stopping) return
        main.removeCallbacksAndMessages(null)
        watch = null
        status.value = null
        if (last?.askedSpotify != true) {
            stopping = false
            return finish()
        }
        stopping = true
        // Android can ignore an app that is no longer in front, so this does not wait for the music.
        restoreVolume()
        val now = SystemClock.elapsedRealtime()
        val lateUntil = maxOf(last.mayStartUntil, now + STOP_HOLD_MS + POST_STOP_MS)
        wake.acquire((lateUntil - now).coerceAtLeast(STOP_HOLD_MS) + 5_000L)
        val hadTransient = focusGain == AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
        // For good, unlike the pause while someone answers.
        val granted = takeFocus(AudioManager.AUDIOFOCUS_GAIN)
        if (hadTransient || !granted || audio.isMusicActive)
            press(KeyEvent.KEYCODE_MEDIA_PAUSE, forceGlobal = true)
        main.postDelayed(
            { if (audio.isMusicActive) press(KeyEvent.KEYCODE_MEDIA_PAUSE) },
            1_000L,
        )
        main.postDelayed(
            {
                restoreVolume()
                releaseFocus()
                val watchUntil =
                    maxOf(last.mayStartUntil, SystemClock.elapsedRealtime() + POST_STOP_MS)
                main.postDelayed({ stopLateStart(watchUntil) }, POST_STOP_FIRST_CHECK_MS)
            },
            STOP_HOLD_MS,
        )
    }

    /** A link can start after the alarm it was for, or Spotify can resume when focus returns. Only Spotify gets delayed pause commands. */
    private fun stopLateStart(until: Long) {
        var pausedAfterRelease = false
        val look =
            object : Runnable {
                override fun run() {
                    if (audio.isMusicActive) {
                        press(KeyEvent.KEYCODE_MEDIA_PAUSE)
                        pausedAfterRelease = true
                        if (SystemClock.elapsedRealtime() < until)
                            main.postDelayed(this, TICK_MS)
                        else {
                            stopping = false
                            restoreVolume()
                            maybeRestoreBluetooth()
                            releaseWake()
                        }
                    } else if (!pausedAfterRelease && SystemClock.elapsedRealtime() < until) {
                        main.postDelayed(this, TICK_MS)
                    } else {
                        stopping = false
                        restoreVolume()
                        maybeRestoreBluetooth()
                        releaseWake()
                    }
                }
            }
        look.run()
    }

    private fun finish() {
        stopping = false
        restoreVolume()
        releaseFocus()
        maybeRestoreBluetooth()
        releaseWake()
    }

    private fun maybeRestoreBluetooth() {
        if (!routineRequested) return
        routineRequested = false
        if (restoreBluetooth) SpotifyRoutine.sendSignal(app, SpotifyRoutine.RoutineFile.BLUETOOTH)
    }

    private fun step() {
        val watch = watch ?: return
        wake.acquire(TICK_MS * 10)
        val now = SystemClock.elapsedRealtime()
        // Before the link opens, any music counts. Afterwards, only music that can be heard here.
        val music = audio.isMusicActive && (!watch.askedSpotify || heard())
        when (watch.next(now, music, RingActivity.front, RingActivity.openedAt)) {
            SpotifyWatch.Step.WAIT -> Unit
            SpotifyWatch.Step.OPEN -> open(watch)
            SpotifyWatch.Step.PLAY -> press(KeyEvent.KEYCODE_MEDIA_PLAY)
            SpotifyWatch.Step.MUSIC -> {
                Log.i("Alarmoment", "Spotify plays")
                played = true
                prefs.edit {
                    remove(MISSED)
                    remove(MISSED_REASON)
                }
                ringer?.music()
            }
            SpotifyWatch.Step.BACKUP -> {
                val reason =
                    when (watch.backupCause) {
                        SpotifyWatch.BackupCause.NO_SCREEN -> MissReason.NO_SCREEN
                        SpotifyWatch.BackupCause.OLD_WINDOW -> MissReason.OLD_WINDOW
                        else ->
                            blocker()
                                ?: if (openedLocked) MissReason.LOCKED_SILENT
                                else MissReason.SILENT
                    }
                missed(reason)
            }
        }
        status.value = watch.status
        followVolume()
        if (watch.returnNow(now, RingActivity.front)) AlarmDisplay.backFromSpotify(app, controls)
    }

    private fun open(watch: SpotifyWatch) {
        val link = SpotifySound.pick(sound, prefs.getString(LAST, null))
        raiseVolume()
        // Other music was silenced already. Release alarm focus before asking Spotify to play.
        releaseFocus()
        openedLocked = deviceLocked()
        controls = app.engine().delivery.showing
        // A strict alarm must not count this as leaving, nor fight over the screen.
        RingActivity.allowLeave(app, SpotifyWatch.RETURN_MS + 1_000L, once = true)
        val host: Context = RingActivity.active() ?: app
        try {
            SpotifySound.launch(host, checkNotNull(link))
            asked = alarm
            prefs.edit { putString(LAST, link) }
        } catch (e: RuntimeException) {
            Log.w("Alarmoment", "Spotify did not open " + e.javaClass.simpleName)
            watch.failed()
            missed(MissReason.OPEN_FAILED)
        }
    }

    private fun missed(reason: MissReason) {
        Log.i("Alarmoment", "Spotify fallback reason=$reason · using the backup sound")
        status.value = SpotifyWatch.Status.BACKUP
        if (!played)
            prefs.edit {
                putLong(MISSED, System.currentTimeMillis())
                putString(MISSED_REASON, reason.name)
            }
        // Music that plays where nobody hears it must not go on beside the backup sound.
        if (audio.isMusicActive) takeFocus(AudioManager.AUDIOFOCUS_GAIN)
        ringer?.backup()
    }

    /** What has to be true before Spotify is worth a try, or the reason it is skipped. */
    private fun blocker(): MissReason? =
        when {
            !app.unlocked() -> MissReason.DIRECT_BOOT
            SpotifySound.links(sound).isEmpty() -> MissReason.SILENT
            !SpotifySound.installed(app) -> MissReason.NOT_INSTALLED
            audio.getStreamVolume(AudioManager.STREAM_ALARM) <= 0 -> MissReason.MUTED_ALARM
            audio.mode != AudioManager.MODE_NORMAL -> MissReason.IN_CALL
            mediaSilenced() -> MissReason.DND
            elsewhere() && !(bluetooth && hasBluetoothMediaOutput(audio)) -> MissReason.OTHER_OUTPUT
            elsewhere() && bluetooth && !isMediaAudible(audio) -> MissReason.MUTED_MEDIA
            else -> null
        }

    private fun heard() = isMediaAudible(audio) && reachesPerson()

    /** A call, Do Not Disturb or headphones that were not chosen for alarms would hide the music. */
    private fun reachesPerson() =
        audio.mode == AudioManager.MODE_NORMAL &&
            !mediaSilenced() &&
            (!elsewhere() || bluetooth && hasBluetoothMediaOutput(audio))

    private fun elsewhere() = mediaRoutedElsewhere(audio.activeMediaOutputTypes(), audio.outputTypes())

    private fun deviceLocked() = runCatching { keyguard.isDeviceLocked }.getOrDefault(false)

    private fun keyguardLocked() = runCatching { keyguard.isKeyguardLocked }.getOrDefault(false)

    private fun mediaSilenced(): Boolean {
        val filter = notifications.currentInterruptionFilter
        val categories =
            if (Build.VERSION.SDK_INT >= 30 && filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                runCatching { notifications.consolidatedNotificationPolicy.priorityCategories }.getOrNull()
            else null
        return isMediaSilenced(filter, Build.VERSION.SDK_INT, categories)
    }

    /** Spotify plays at media volume. Give it the alarm's, and remember what it was. */
    private fun raiseVolume() {
        if (audio.isVolumeFixed || elsewhere()) return
        if (!prefs.contains(BEFORE))
            prefs.edit { putInt(BEFORE, audio.getStreamVolume(AudioManager.STREAM_MUSIC)) }
        setVolume(target())
    }

    private fun followVolume() {
        if (level == 0) return
        // Someone pressed a volume key, or headphones with their own volume arrived.
        if (elsewhere() || audio.getStreamVolume(AudioManager.STREAM_MUSIC) != level) level = 0
        else target().let { if (it != level) setVolume(it) }
    }

    private fun setVolume(index: Int) {
        if (index > 0 && runCatching { audio.isStreamMute(AudioManager.STREAM_MUSIC) }.getOrDefault(false))
            runCatching { audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0) }
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, index, 0) }
        level = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        prefs.edit { putInt(RAISED, level) }
    }

    /** The media step that matches the alarm volume, or a softer one while it rises. */
    private fun target(): Int {
        val alarm =
            audio.getStreamVolume(AudioManager.STREAM_ALARM).toFloat() /
                audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        val full =
            (audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * alarm).roundToInt().coerceAtLeast(1)
        val gain = ramp?.after(SystemClock.elapsedRealtime() - began)?.gain(0f) ?: return full
        return runCatching {
                val wanted = loudness(full) + 20 * log10(gain)
                (full downTo 1).firstOrNull { loudness(it) <= wanted } ?: 1
            }
            .getOrDefault(full)
    }

    private fun loudness(index: Int) =
        audio.getStreamVolumeDb(
            AudioManager.STREAM_MUSIC,
            index,
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        )

    /** Waits until headphones are gone, because they have a volume of their own. */
    private fun restoreVolume() {
        val before = prefs.getInt(BEFORE, -1)
        if (before < 0 || watch != null || elsewhere()) return
        val now = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        // The last notes of an alarm must not get louder.
        if (before > now && audio.isMusicActive) return
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, before, 0) }
        // If Android ignored that, the next time counts.
        if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) == before) forgetVolume()
    }

    /**
     * What an alarm could not put back, such as with headphones or when Android ended the app. By
     * now, someone may have chosen another volume, and that stays.
     */
    fun restoreVolumeLater() {
        if (!prefs.contains(BEFORE) || watch != null || elsewhere()) return
        val now = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (now == prefs.getInt(RAISED, now)) restoreVolume() else forgetVolume()
    }

    fun forgetVolume() {
        level = 0
        prefs.edit {
            remove(BEFORE)
            remove(RAISED)
        }
    }

    /** The same request again only changes its kind, so there is always one to give back. */
    private fun takeFocus(gain: Int): Boolean {
        val request =
            AudioFocusRequest.Builder(gain)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .build()
        val result =
            runCatching { audio.requestAudioFocus(request) }
                .getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        val granted = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (granted) {
            focus = request
            focusGain = gain
        } else {
            Log.w("Alarmoment", "Spotify focus request failed gain=$gain result=$result")
        }
        return granted
    }

    private fun releaseFocus() {
        focus?.let { runCatching { audio.abandonAudioFocusRequest(it) } }
        focus = null
        focusGain = 0
    }

    private fun releaseWake() {
        if (wake.isHeld) wake.release()
    }

    private fun press(key: Int, forceGlobal: Boolean = false) {
        val time = SystemClock.uptimeMillis()
        val dispatchGlobally =
            forceGlobal ||
                (key == KeyEvent.KEYCODE_MEDIA_PLAY &&
                    watch?.askedSpotify == true &&
                    !RingActivity.front &&
                    !keyguardLocked())
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val event = KeyEvent(time, time, action, key, 0)
            val button =
                Intent(Intent.ACTION_MEDIA_BUTTON)
                    .setPackage(SpotifySound.app(app))
                    .putExtra(Intent.EXTRA_KEY_EVENT, event)
            runCatching { app.sendOrderedBroadcast(button, null) }
            if (dispatchGlobally) runCatching { audio.dispatchMediaKeyEvent(event) }
        }
    }

    companion object {
        private const val TICK_MS = 500L
        private const val ROUTINE_WAIT_MS = 3_000L
        private const val ROUTINE_POLL_MS = 250L
        private const val STOP_HOLD_MS = 2_000L
        private const val POST_STOP_MS = 3_000L
        private const val POST_STOP_FIRST_CHECK_MS = 250L
        private const val LAST = "lastSpotify"
        private const val BEFORE = "mediaBeforeSpotify"
        private const val RAISED = "mediaForSpotify"

        /** When an alarm last had to use the backup sound, until Spotify plays again. */
        const val MISSED = "spotifyMissed"

        /** Why the last Spotify alarm used the backup sound, until Spotify plays again. */
        const val MISSED_REASON = "spotifyMissedReason"

        fun lastMissReason(prefs: SharedPreferences): MissReason? {
            if (!prefs.contains(MISSED)) return null
            val raw = prefs.getString(MISSED_REASON, null) ?: return null
            return runCatching { MissReason.valueOf(raw) }.getOrNull()
        }

        internal fun mediaRoutedElsewhere(activeRoutes: List<Int>?, allOutputs: List<Int>): Boolean =
            if (!activeRoutes.isNullOrEmpty())
                activeRoutes.any { it in elsewhereTypes } &&
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER !in activeRoutes
            else allOutputs.any { it in elsewhereTypes }

        internal fun isMediaSilenced(filter: Int, sdkInt: Int, priorityCategories: Int?): Boolean =
            when (filter) {
                NotificationManager.INTERRUPTION_FILTER_NONE,
                NotificationManager.INTERRUPTION_FILTER_ALARMS -> true
                NotificationManager.INTERRUPTION_FILTER_PRIORITY ->
                    sdkInt < 30 ||
                        priorityCategories == null ||
                        (priorityCategories and NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA) == 0
                else -> false
            }

        /** Where media plays instead of the phone's speaker. Older versions never report the new types. */
        @SuppressLint("InlinedApi")
        private val elsewhereTypes =
            setOf(
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_BLE_SPEAKER,
                AudioDeviceInfo.TYPE_HEARING_AID,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_LINE_ANALOG,
                AudioDeviceInfo.TYPE_HDMI,
            )
    }
}
