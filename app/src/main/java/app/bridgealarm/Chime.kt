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
    private val attributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    private var player: MediaPlayer? = null
    private var fallback: Ringtone? = null
    private var vibrating = false
    private var finished: ((Boolean) -> Unit)? = null

    override fun start(loop: Boolean) {
        stop()
        val engine = c.engine()
        val requested =
            engine.data.value.ringing.firstOrNull()?.sound.orEmpty().ifBlank { library.defaultId }
        val options = engine.options.read()
        if (loop && options.vibrate) vibrate()
        prepare(library.sound(requested), loop, if (loop) options.fadeSeconds else 0)
    }

    fun preview(sound: Sound, completed: (Boolean) -> Unit) {
        stop()
        if (c.engine().data.value.ringing.isNotEmpty()) {
            completed(false)
            return
        }
        finished = completed
        prepare(sound, false, 0)
    }

    private fun prepare(sound: Sound, loop: Boolean, fadeSeconds: Int) {
        val media = runCatching { MediaPlayer() }.getOrNull()
        if (media == null) {
            if (loop) useSystemAlarm() else endPreview(false)
            return
        }
        player = media
        fun failed() {
            if (player !== media) return
            releaseMedia()
            if (!loop) endPreview(false)
            else if (sound.id != DEFAULT_SOUND) {
                Log.w("Alarmoment", "Sound unavailable · using bundled fallback")
                prepare(library.sound(DEFAULT_SOUND), true, 0)
            } else useSystemAlarm()
        }
        val watchdog = Runnable { failed() }
        try {
            media.setAudioAttributes(attributes)
            if (sound.imported) {
                FileInputStream(checkNotNull(library.file(sound.id))).use {
                    media.setDataSource(it.fd)
                }
            } else {
                c.resources.openRawResourceFd(sound.raw).use {
                    media.setDataSource(it.fileDescriptor, it.startOffset, it.length)
                }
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
                    if (fadeSeconds > 0)
                        runCatching {
                            val ramp =
                                VolumeShaper.Configuration.Builder()
                                    .setDuration(fadeSeconds.coerceIn(1, 90) * 1000L)
                                    .setCurve(
                                        floatArrayOf(0f, .45f, 1f),
                                        floatArrayOf(.20f, .55f, 1f),
                                    )
                                    .build()
                            media.createVolumeShaper(ramp).apply(VolumeShaper.Operation.PLAY)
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
            else @Suppress("DEPRECATION") vibrator.vibrate(effect, attributes)
            vibrating = true
        }
    }

    private fun useSystemAlarm() {
        Log.w("Alarmoment", "Using system alarm fallback")
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            fallback =
                RingtoneManager.getRingtone(c, uri)?.apply {
                    audioAttributes = attributes
                    isLooping = true
                    play()
                }
        }
    }

    private fun endPreview(success: Boolean) {
        val done = finished
        stop()
        done?.invoke(success)
    }

    private fun releaseMedia() {
        val current = player
        player = null
        main.removeCallbacksAndMessages(null)
        runCatching { current?.release() }
    }

    override fun stop() {
        finished = null
        releaseMedia()
        runCatching { fallback?.stop() }
        fallback = null
        if (vibrating) runCatching { vibrator.cancel() }
        vibrating = false
    }
}
