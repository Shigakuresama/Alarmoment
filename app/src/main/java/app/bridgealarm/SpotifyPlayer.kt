package app.bridgealarm

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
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

    /** Null while no alarm rings with Spotify. */
    val status = MutableStateFlow<SpotifyWatch.Status?>(null)

    private val main = Handler(Looper.getMainLooper())
    private val audio = app.getSystemService(AudioManager::class.java)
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

    /** The alarm whose link was opened. It is never opened twice, over a half-typed answer. */
    private var asked = ""
    private var controls = false
    private var focus: AudioFocusRequest? = null

    /** Whether Spotify played for this alarm. */
    private var played = false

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
    ) {
        main.removeCallbacksAndMessages(null)
        val now = SystemClock.elapsedRealtime()
        // The next alarm in a row with the same links goes on with what the last one started.
        val goesOn = watch != null && asked == this.alarm && this.sound == sound
        if (goesOn) asked = alarm
        val again = asked == alarm
        val before = watch.takeIf { goesOn || this.alarm == alarm }
        if (before == null && this.alarm != alarm) played = false
        this.alarm = alarm
        this.sound = sound
        this.ramp = ramp
        this.ringer = ringer
        began = now
        bluetooth = output == AlarmAudioOutput.BLUETOOTH
        if (!available()) {
            watch = before ?: SpotifyWatch.start(now).apply { failed() }
            return missed()
        }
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
    fun pause() {
        ringer = null
        main.removeCallbacksAndMessages(null)
        val watch = watch ?: return releaseWake()
        // A link that is not open by now would open over a started answer.
        if (watch.askedSpotify) keepQuiet(watch.mayStartUntil) else watch.failed()
        releaseWake()
    }

    /** Spotify pauses now, and also if it starts late. */
    private fun keepQuiet(until: Long) {
        takeFocus(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        val late =
            object : Runnable {
                override fun run() {
                    if (audio.isMusicActive) takeFocus(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    if (SystemClock.elapsedRealtime() < until) main.postDelayed(this, TICK_MS)
                }
            }
        main.postDelayed(late, TICK_MS)
    }

    /** The alarm is over, or another one rings. */
    fun stop() {
        ringer = null
        main.removeCallbacksAndMessages(null)
        val last = watch
        watch = null
        status.value = null
        if (last?.askedSpotify != true) return finish()
        // Android can ignore an app that is no longer in front, so this does not wait for the music.
        restoreVolume()
        wake.acquire(SpotifyWatch.LATE_MS + 5_000L)
        // For good, unlike the pause while someone answers.
        takeFocus(AudioManager.AUDIOFOCUS_GAIN)
        main.postDelayed({ if (audio.isMusicActive) press(KeyEvent.KEYCODE_MEDIA_PAUSE) }, 1_000L)
        val until = last.mayStartUntil
        main.postDelayed(
            {
                finish()
                if (SystemClock.elapsedRealtime() < until) stopLateStart(until)
            },
            2_000L,
        )
    }

    /** A link can start after the alarm it was for. Only Spotify gets this, once. */
    private fun stopLateStart(until: Long) {
        val look =
            object : Runnable {
                override fun run() {
                    if (audio.isMusicActive) press(KeyEvent.KEYCODE_MEDIA_PAUSE)
                    else if (SystemClock.elapsedRealtime() < until) main.postDelayed(this, TICK_MS)
                }
            }
        look.run()
    }

    private fun finish() {
        restoreVolume()
        releaseFocus()
        releaseWake()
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
                prefs.edit { remove(MISSED) }
                ringer?.music()
            }
            SpotifyWatch.Step.BACKUP -> missed()
        }
        status.value = watch.status
        followVolume()
        if (watch.returnNow(now, RingActivity.front)) AlarmDisplay.backFromSpotify(app, controls)
    }

    private fun open(watch: SpotifyWatch) {
        val link = SpotifySound.pick(sound, prefs.getString(LAST, null))
        raiseVolume()
        controls = app.engine().delivery.showing
        // A strict alarm must not count this as leaving, nor fight over the screen.
        RingActivity.allowLeave(app, SpotifyWatch.RETURN_MS + 1_000L, once = true)
        try {
            app.startActivity(SpotifySound.open(app, checkNotNull(link)))
            asked = alarm
            prefs.edit { putString(LAST, link) }
        } catch (e: RuntimeException) {
            Log.w("Alarmoment", "Spotify did not open " + e.javaClass.simpleName)
            watch.failed()
            missed()
        }
    }

    private fun missed() {
        Log.i("Alarmoment", "Spotify is silent · using the backup sound")
        status.value = SpotifyWatch.Status.BACKUP
        if (!played) prefs.edit { putLong(MISSED, System.currentTimeMillis()) }
        // Music that plays where nobody hears it must not go on beside the backup sound.
        if (audio.isMusicActive) takeFocus(AudioManager.AUDIOFOCUS_GAIN)
        ringer?.backup()
    }

    /** What has to be true before Spotify is worth a try. */
    private fun available() =
        app.unlocked() &&
            SpotifySound.links(sound).isNotEmpty() &&
            SpotifySound.installed(app) &&
            audio.getStreamVolume(AudioManager.STREAM_ALARM) > 0 &&
            reachesPerson()

    private fun heard() = isMediaAudible(audio) && reachesPerson()

    /** A call, Do Not Disturb or headphones that were not chosen for alarms would hide the music. */
    private fun reachesPerson() =
        audio.mode == AudioManager.MODE_NORMAL &&
            !mediaSilenced() &&
            (!elsewhere() || bluetooth && hasBluetoothOutput(audio))

    private fun elsewhere() = audio.outputTypes().any { it in elsewhereTypes }

    private fun mediaSilenced(): Boolean =
        when (notifications.currentInterruptionFilter) {
            NotificationManager.INTERRUPTION_FILTER_NONE -> true
            NotificationManager.INTERRUPTION_FILTER_PRIORITY ->
                // Older versions don't say whether media is allowed.
                Build.VERSION.SDK_INT < 30 ||
                    runCatching {
                            notifications.consolidatedNotificationPolicy.priorityCategories and
                                NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA == 0
                        }
                        .getOrDefault(true)
            else -> false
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
    private fun takeFocus(gain: Int) {
        val request =
            AudioFocusRequest.Builder(gain)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .build()
        focus = request
        runCatching { audio.requestAudioFocus(request) }
    }

    private fun releaseFocus() {
        focus?.let { runCatching { audio.abandonAudioFocusRequest(it) } }
        focus = null
    }

    private fun releaseWake() {
        if (wake.isHeld) wake.release()
    }

    private fun press(key: Int) {
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val button =
                Intent(Intent.ACTION_MEDIA_BUTTON)
                    .setPackage(SpotifySound.app(app))
                    .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(action, key))
            runCatching { app.sendOrderedBroadcast(button, null) }
        }
    }

    companion object {
        private const val TICK_MS = 500L
        private const val LAST = "lastSpotify"
        private const val BEFORE = "mediaBeforeSpotify"
        private const val RAISED = "mediaForSpotify"

        /** When an alarm last had to use the backup sound, until Spotify plays again. */
        const val MISSED = "spotifyMissed"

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
