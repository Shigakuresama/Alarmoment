package app.bridgealarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A failed foreground-service launch has no player to recover. Post one system-owned alarm instead.
 * Never try to bypass notification, volume or channel settings. The player still owns its separate
 * bad-file recovery path.
 */
internal class BackupAlert(private val app: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val engine
        get() = app.engine()

    private var attached = false
    var mainResumed = false
    var showing = false
        private set

    fun showControls(visible: Boolean) {
        if (showing == visible) return
        showing = visible
        if (!visible || !attached || engine.data.value.ringing.isEmpty()) return
        // Keep the notification available for a return from Home. The visible activity is
        // already handling this alarm and no longer needs a persistent heads-up prompt.
        runCatching {
            notifications.notify(Notices.RINGING_ID, Notices.ringing(app, onScreen = true))
        }
    }

    val failed = MutableStateFlow(false)
    private val timeout = Runnable { warn() }

    fun start(
        launch: () -> Unit = {
            checkNotNull(app.startForegroundService(Intent(app, SoundService::class.java)))
        },
    ) {
        main.post {
            if (engine.data.value.ringing.isEmpty() || attached || failed.value) return@post
            main.removeCallbacks(timeout)
            main.postDelayed(timeout, 3500)
            try {
                launch()
            } catch (_: RuntimeException) {
                warn()
            }
            // Only a fresh, validated alarm can request the optional one-time interruption.
            // Service restarts, periodic checks and leaving the challenge never bring it back.
            if (!mainResumed && engine.data.value.ringing.isNotEmpty())
                AlarmDisplay.openIfAllowed(app)
        }
    }

    fun warn() {
        main.removeCallbacks(timeout)
        if (attached || failed.value || engine.data.value.ringing.isEmpty()) return
        failed.value = true
        engine.prefs.edit { putBoolean("audioStartFailed", true) }
        val affected = tracked()
        engine.noteDelivery(affected) { it.copy(audioFailed = true) }
        runCatching {
            Notices.channels(app)
            if (!notifications.areNotificationsEnabled()) return@runCatching
            val n = Notices.ringing(app, backup = true)
            n.flags = n.flags or Notification.FLAG_INSISTENT
            notifications.notify(ID, n)
            // Android accepts the call even when the channel is off. Only claim a real alert.
            if (enabled(app)) engine.noteDelivery(affected) { it.copy(backupAlertPosted = true) }
        }
    }

    private fun tracked() =
        engine.data.value.ringing.filter { it.tracked }.map { it.id to it.fire }

    /** Called on the main thread before starting any media, including sticky recovery. */
    fun acquired() {
        attached = true
        // The player started after all. If it fails now, [warn] records that again.
        if (failed.value) engine.noteDelivery(tracked()) { it.copy(audioFailed = false) }
        cancel()
    }

    fun detached() {
        attached = false
    }

    fun clear() {
        main.post {
            if (engine.data.value.ringing.isEmpty()) {
                attached = false
                cancel()
            }
        }
    }

    private fun cancel() {
        main.removeCallbacks(timeout)
        notifications.cancel(ID)
        failed.value = false
    }

    companion object {
        const val ID = 79
        const val CHANNEL = "alarm_backup"

        fun createChannel(manager: NotificationManager) {
            val channel =
                NotificationChannel(
                        CHANNEL,
                        tr("Backup alarm sound", "Sonido de respaldo"),
                        NotificationManager.IMPORTANCE_HIGH,
                    )
                    .apply {
                        description =
                            tr(
                                "Sounds only if alarm playback cannot start.",
                                "Solo suena si no se puede iniciar la alarma.",
                            )
                        setSound(
                            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ALARM)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build(),
                        )
                        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    }
            manager.createNotificationChannel(channel)
        }

        fun enabled(c: Context): Boolean {
            val manager = c.getSystemService(NotificationManager::class.java)
            val channel = manager.getNotificationChannel(CHANNEL) ?: return false
            return manager.areNotificationsEnabled() &&
                channel.sound != null &&
                channel.importance >= NotificationManager.IMPORTANCE_DEFAULT
        }
    }
}
