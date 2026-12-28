package app.bridgealarm

import android.os.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

interface AlarmAudio {
    fun ring(elapsedMillis: Long)

    /** Quiet while the person answers. [ring] or [stop] always follows. */
    fun pause() = stop()

    /** Quiet as the alarm is being solved. */
    fun solving() = pause()

    fun stop()
}

/** The foreground service owns the player. A pause always belongs to just one alarm. */
class AudioSession {
    internal data class Pause(val alarmId: String, val saving: Boolean)

    private val main = Handler(Looper.getMainLooper())
    private var output: AlarmAudio? = null
    private var current: String? = null
    private var started = 0L
    private var wake: PowerManager.WakeLock? = null
    private val completionTimeout = Runnable { resume() }
    private val paused = MutableStateFlow<Pause?>(null)
    internal val pause = paused.asStateFlow()
    internal val holdingCompletionLock
        get() = wake?.isHeld == true

    internal fun pausedFor(id: String) = paused.value?.alarmId == id

    private fun accepts(id: String) = (current ?: paused.value?.alarmId ?: id) == id

    fun attach(chime: AlarmAudio, power: PowerManager, id: String) {
        if (output === chime && current == id) return
        output = chime
        if (wake == null)
            wake = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Alarmoment:completion")
        advance(id)
    }

    fun advance(id: String) {
        current = id
        started = SystemClock.elapsedRealtime()
        // An edit or even the final answer can reach us before the service attaches.
        if (pausedFor(id)) {
            if (paused.value?.saving == true) protectCompletion()
            output?.stop()
            return
        }
        clearPause()
        output?.ring(0L)
    }

    /** Keep a visible attempt quiet without a countdown or a wake lock. */
    fun interact(id: String, task: Task = Task.PHRASE) {
        if (!task.isChallenge) return
        if (!accepts(id) || pausedFor(id)) return
        paused.value = Pause(id, saving = false)
        output?.pause()
    }

    fun leftChallenge() {
        if (paused.value?.saving == false) resume()
    }

    fun solved(id: String) {
        val completion = Pause(id, saving = true)
        if (!accepts(id) || paused.value == completion) return
        // Only a completed answer gets a short guard while the database records it.
        // If saving fails and the service is still active, the alarm must not remain silent.
        paused.value = completion
        output?.solving()
        protectCompletion()
        main.postDelayed(completionTimeout, 5000L)
    }

    /** The service can attach after the answer, or reattach before the write finishes. */
    private fun protectCompletion() {
        if (!holdingCompletionLock) wake?.acquire(8000L)
    }

    private fun resume() {
        val id = paused.value?.alarmId ?: return
        clearPause()
        // Keep the original gradual-volume timeline when leaving an unfinished challenge.
        if (id == current) output?.ring(SystemClock.elapsedRealtime() - started)
    }

    private fun clearPause() {
        main.removeCallbacks(completionTimeout)
        wake?.apply { if (isHeld) release() }
        paused.value = null
    }

    fun detach() {
        clearPause()
        output?.stop()
        output = null
        current = null
        wake = null
    }
}
