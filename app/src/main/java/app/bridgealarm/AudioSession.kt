package app.bridgealarm

import android.os.*
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow

interface AlarmAudio {
    fun ring(elapsedMillis: Long)

    fun stop()
}

/** Only the active foreground service owns audio. Activity recreation can't extend the pause. */
class AudioSession {
    private val main = Handler(Looper.getMainLooper())
    private var output: AlarmAudio? = null
    private var current: String? = null
    private var pausedForInput = false
    private var started = 0L
    private var wake: PowerManager.WakeLock? = null
    private val used = mutableSetOf<String>()
    val quiet = MutableStateFlow(false)
    private val timeout = Runnable { resume() }

    fun attach(chime: AlarmAudio, power: PowerManager, id: String) {
        if (output === chime && current == id) return
        output = chime
        if (wake == null)
            wake = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BridgeAlarm:quiet")
        advance(id)
    }

    fun advance(id: String) {
        main.removeCallbacks(timeout)
        current = id
        pausedForInput = false
        quiet.value = false
        wake?.apply { if (isHeld) release() }
        started = SystemClock.elapsedRealtime()
        output?.ring(0L)
    }

    fun typing(id: String, seconds: Int = 30) {
        if (output == null || current != id || !used.add(id)) return
        pausedForInput = true
        hush(seconds.coerceIn(15, 60) * 1000L)
    }

    fun solved() {
        pausedForInput = false
        if (output != null) hush(5000)
    }

    fun leftChallenge() {
        if (pausedForInput) resume()
    }

    private fun hush(ms: Long) {
        main.removeCallbacks(timeout)
        wake?.apply {
            if (isHeld) release()
            acquire(ms + 3000)
        }
        output?.stop()
        quiet.value = true
        main.postDelayed(timeout, ms)
        Log.i("Alarmoment", "audio paused ms=" + ms)
    }

    fun resume() {
        pausedForInput = false
        main.removeCallbacks(timeout)
        // The original rise continues across a typing pause or failed answer.
        if (quiet.value) output?.ring(SystemClock.elapsedRealtime() - started)
        quiet.value = false
        wake?.apply { if (isHeld) release() }
    }

    fun detach() {
        main.removeCallbacks(timeout)
        output?.stop()
        output = null
        current = null
        pausedForInput = false
        used.clear()
        quiet.value = false
        wake?.apply { if (isHeld) release() }
        wake = null
    }
}
