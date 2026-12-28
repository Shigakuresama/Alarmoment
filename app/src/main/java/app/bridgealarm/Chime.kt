package app.bridgealarm

import android.content.Context
import android.media.*
import android.os.*
import android.util.Log
import java.io.FileInputStream

// Media callbacks and stop always run on the main thread. A stopped or superseded
// player must never start later, even if preparation finishes after the right answer.
class Chime(private val c: Context) : AlarmAudio {
    private val main = Handler(Looper.getMainLooper())
    private val library = c.engine().sounds
    private val vibrator = c.getSystemService(Vibrator::class.java)
    private val audioManager = c.getSystemService(AudioManager::class.java)
    private var routeCallback: AudioDeviceCallback? = null
    private val alarmAttributes = audioAttributesFor(AudioAttributes.USAGE_ALARM)

    private fun audioAttributesFor(usage: Int) =
        AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

    private var player: MediaPlayer? = null
    private var shaper: VolumeShaper? = null
    private var fallback: Ringtone? = null
    private var vibrating = false
    private var finished: ((Boolean) -> Unit)? = null

    /** Whether this alarm uses Spotify. A preview must never stop the music of an alarm. */
    private var spotify = false

    override fun ring(elapsedMillis: Long) {
        silence()
        val engine = c.engine()
        val alarm = engine.data.value.ringing.firstOrNull()
        val requested = alarm?.sound.orEmpty().ifBlank { library.defaultId }
        val options = engine.options.read()
        if (options.vibrate) vibrate()
        val ramp = AlarmRamp.from(options.fadeSeconds, options.fadeStartPercent, elapsedMillis)
        if (alarm != null && SpotifySound.owns(requested))
            return ringSpotify(
                alarm,
                requested,
                ramp,
                options.audioOutput,
                options.spotifySpeakerRoutine,
                options.spotifyRestoreBluetooth,
            )
        stopSpotify()
        prepare(library.sound(requested), true, ramp, options.audioOutput)
    }

    private fun ringSpotify(
        alarm: Alarm,
        sound: String,
        ramp: AlarmRamp?,
        output: AlarmAudioOutput,
        speakerRoutine: Boolean,
        restoreBluetooth: Boolean,
    ) {
        spotify = true
        val began = SystemClock.elapsedRealtime()
        val ringer =
            object : SpotifyPlayer.Ringer {
                override fun music() = silence(vibration = false)

                override fun backup() {
                    silence(vibration = false)
                    prepare(
                        library.backup(),
                        true,
                        ramp?.after(SystemClock.elapsedRealtime() - began),
                        // At media volume, it would pass for the music that is missing.
                        if (output == AlarmAudioOutput.BLUETOOTH) AlarmAudioOutput.SPEAKER
                        else output,
                    )
                }
            }
        c.engine()
            .spotify
            .ring(
                "${alarm.id}@${alarm.fire}",
                sound,
                ramp,
                output,
                ringer,
                speakerRoutine = speakerRoutine,
                restoreBluetooth = restoreBluetooth,
            )
    }

    private fun stopSpotify() {
        if (spotify) c.engine().spotify.stop()
        spotify = false
    }

    fun preview(sound: Sound, completed: (Boolean) -> Unit) {
        stop()
        if (c.engine().data.value.ringing.isNotEmpty()) {
            completed(false)
            return
        }
        finished = completed
        prepare(sound, false, null, c.engine().options.read().audioOutput)
    }

    private fun prepare(
        sound: Sound,
        loop: Boolean,
        ramp: AlarmRamp?,
        output: AlarmAudioOutput,
        forceSpeaker: Boolean = false,
    ) {
        val media = runCatching { MediaPlayer() }.getOrNull()
        if (media == null) {
            if (loop) useSystemAlarm() else endPreview(false)
            return
        }
        player = media
        val started = SystemClock.elapsedRealtime()
        fun currentRamp() = ramp?.after(SystemClock.elapsedRealtime() - started)

        val choice = if (forceSpeaker) AlarmAudioOutput.SPEAKER else output
        val plan =
            AudioOutputPolicy.resolve(
                choice,
                audioManager.outputTypes(),
                mediaAudible = isMediaAudible(audioManager),
            )
        Log.i("Alarmoment", "route=$choice usage=${plan.usage} device=${plan.preferredDeviceType} fallback=${plan.fellBackToSpeaker}")
        c.engine().diagnostics.record(Diagnostic.AUDIO_ROUTE_RESOLVED)
        val bluetooth = choice == AlarmAudioOutput.BLUETOOTH && !plan.fellBackToSpeaker

        fun switchToSpeaker() {
            if (player !== media) return
            releaseMedia()
            Log.i("Alarmoment", "Speaker fallback")
            prepare(sound, loop, currentRamp(), output, forceSpeaker = true)
        }

        fun failed() {
            if (player !== media) return
            releaseMedia()
            if (!loop) endPreview(false)
            else if (sound.id != DEFAULT_SOUND) {
                Log.w("Alarmoment", "Sound unavailable · using bundled fallback")
                prepare(
                    library.sound(DEFAULT_SOUND),
                    true,
                    currentRamp(),
                    output,
                    forceSpeaker = forceSpeaker || plan.fellBackToSpeaker,
                )
            } else useSystemAlarm()
        }
        val watchdog = Runnable { failed() }
        try {
            media.setAudioAttributes(audioAttributesFor(plan.usage))
            if (sound.imported) {
                FileInputStream(checkNotNull(library.file(sound.id))).use {
                    media.setDataSource(it.fd)
                }
            } else {
                c.resources.openRawResourceFd(sound.raw).use {
                    media.setDataSource(it.fileDescriptor, it.startOffset, it.length)
                }
            }
            val target = findOutputDevice(audioManager, plan.preferredDeviceType)
            val accepted =
                target != null &&
                    runCatching { media.setPreferredDevice(target) }.getOrDefault(false)
            Log.i("Alarmoment", "setPreferredDevice=$accepted")
            if (bluetooth && !accepted) return switchToSpeaker()
            // A later connection must never interrupt an alarm already playing on the speaker.
            if (loop && bluetooth && target != null) {
                val routedId = target.id
                val callback =
                    object : AudioDeviceCallback() {
                        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
                            if (
                                player === media &&
                                    (removed.any { it.id == routedId } ||
                                        !hasBluetoothOutput(audioManager))
                            )
                                switchToSpeaker()
                        }
                    }
                routeCallback = callback
                val registered = runCatching {
                    audioManager.registerAudioDeviceCallback(callback, main)
                }
                // A disconnect between enumeration and registration won't send a removal event.
                if (registered.isFailure || !hasBluetoothOutput(audioManager))
                    return switchToSpeaker()
            }
            media.isLooping = loop
            if (loop) media.setWakeMode(c, PowerManager.PARTIAL_WAKE_LOCK)
            media.setOnErrorListener { _, _, _ ->
                failed()
                true
            }
            media.setOnCompletionListener {
                if (player === media) {
                    if (loop) failed() else endPreview(true)
                }
            }
            media.setOnPreparedListener {
                main.removeCallbacks(watchdog)
                if (player !== media) return@setOnPreparedListener
                if (!loop && c.engine().data.value.ringing.isNotEmpty()) {
                    endPreview(false)
                    return@setOnPreparedListener
                }
                try {
                    // A player that cannot shape volume must still ring.
                    currentRamp()?.let { rise ->
                        shaper = runCatching { rise.attach(media) }.getOrNull()
                    }
                    media.start()
                    Log.i(
                        "Alarmoment",
                        "playback active=" +
                            media.isPlaying +
                            " loop=" +
                            loop +
                            " imported=" +
                            sound.imported,
                    )
                    if (!loop) main.postDelayed({ if (player === media) endPreview(true) }, 12000)
                } catch (_: Exception) {
                    failed()
                }
            }
            main.postDelayed(watchdog, 3000)
            media.prepareAsync()
        } catch (_: Exception) {
            failed()
        }
    }

    private fun vibrate() {
        runCatching {
            val effect = VibrationEffect.createWaveform(longArrayOf(0, 450, 260, 450, 1100), 0)
            if (Build.VERSION.SDK_INT >= 33)
                vibrator.vibrate(
                    effect,
                    VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
                )
            else @Suppress("DEPRECATION") vibrator.vibrate(effect, alarmAttributes)
            vibrating = true
        }
    }

    private fun useSystemAlarm() {
        Log.w("Alarmoment", "Using system alarm fallback")
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            fallback =
                RingtoneManager.getRingtone(c, uri)?.apply {
                    audioAttributes = audioAttributesFor(AudioAttributes.USAGE_ALARM)
                    isLooping = true
                    play()
                }
        }.onFailure { Log.w("Alarmoment", "System alarm " + it.javaClass.simpleName) }
    }

    private fun endPreview(success: Boolean) {
        val done = finished
        stop()
        done?.invoke(success)
    }

    private fun releaseMedia() {
        val current = player
        player = null
        routeCallback?.let { runCatching { audioManager.unregisterAudioDeviceCallback(it) } }
        routeCallback = null
        main.removeCallbacksAndMessages(null)
        runCatching { current?.release() }
        runCatching { shaper?.close() }
        shaper = null
    }

    private fun silence(vibration: Boolean = true) {
        finished = null
        releaseMedia()
        runCatching { fallback?.stop() }
        fallback = null
        if (!vibration) return
        if (vibrating) runCatching { vibrator.cancel() }
        vibrating = false
    }

    override fun pause() {
        silence()
        if (spotify) c.engine().spotify.pause()
    }

    override fun solving() {
        silence()
        if (spotify) {
            val anotherRinging = c.engine().data.value.ringing.size > 1
            c.engine().spotify.pause(permanent = !anotherRinging)
        }
    }

    override fun stop() {
        silence()
        stopSpotify()
    }
}

/** Android evaluates the curve even with the screen off. Hold the returned handle until stop. */
internal fun AlarmRamp.attach(player: MediaPlayer): VolumeShaper {
    val points = FloatArray(9) { it / 8f }
    val config =
        VolumeShaper.Configuration.Builder()
            .setDuration(remainingMillis)
            .setInterpolatorType(VolumeShaper.Configuration.INTERPOLATOR_TYPE_CUBIC_MONOTONIC)
            .setCurve(points, FloatArray(points.size) { gain(points[it]) })
            .build()
    val handle = player.createVolumeShaper(config)
    return try {
        handle.apply(VolumeShaper.Operation.PLAY)
        handle
    } catch (e: RuntimeException) {
        handle.close()
        throw e
    }
}
