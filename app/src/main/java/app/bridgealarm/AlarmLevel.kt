package app.bridgealarm

import android.content.Context
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.*

internal data class AlarmLevel(val current: Int, val maximum: Int) {
    val muted
        get() = current == 0
}

/** Reads only the alarm stream, and only while the main activity is visible. */
internal class VisibleAlarmLevel(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val resolver = context.contentResolver
    private val handler = Handler(Looper.getMainLooper())
    private var watching = false
    private var pending = false
    private val refresh = Runnable {
        pending = false
        if (watching) read()
    }
    private val observer =
        object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                // Device-specific volume keys vary with the output route. Treat the
                // change as a signal and ask AudioManager, without reading Settings values.
                if (watching && !pending) pending = handler.postDelayed(refresh, 100)
            }
        }

    private fun sample(): AlarmLevel {
        val stream = AudioManager.STREAM_ALARM
        return AlarmLevel(
            if (audio.isStreamMute(stream)) 0 else audio.getStreamVolume(stream),
            audio.getStreamMaxVolume(stream),
        )
    }

    var level by mutableStateOf(sample())
        private set

    fun read() {
        level = sample()
    }

    fun attach() {
        if (watching) return
        watching =
            runCatching {
                resolver.registerContentObserver(Settings.System.CONTENT_URI, true, observer)
            }
                .isSuccess
    }

    fun detach() {
        handler.removeCallbacks(refresh)
        pending = false
        if (watching) runCatching { resolver.unregisterContentObserver(observer) }
        watching = false
    }
}
