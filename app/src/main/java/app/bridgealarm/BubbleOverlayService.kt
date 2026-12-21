package app.bridgealarm

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*

/** Started by an opted-in foreground user. No wake locks, exact alarms, or boot starts. */
class BubbleOverlayService : Service() {
    private val store
        get() = (application as BridgeApp).bubbles

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var window: ActiveBubble? = null
    private var dots: BubbleDots? = null
    private var test: Job? = null
    private var listening = false

    private val screen =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_SCREEN_OFF) window?.hide()
            }
        }

    override fun onBind(intent: Intent): IBinder? = null

    private fun controls(): Notification {
        val title = tr("Bubble reminders", "Recordatorios flotantes")
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(
                    BubbleAccess.CHANNEL,
                    title,
                    NotificationManager.IMPORTANCE_LOW,
                )
                .apply {
                    setSound(null, null)
                    setShowBadge(false)
                },
        )
        val open =
            PendingIntent.getActivity(
                this,
                90,
                Intent(this, MainActivity::class.java)
                    .setAction(BubbleAccess.OPEN)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val pause =
            PendingIntent.getService(
                this,
                91,
                Intent(this, BubbleOverlayService::class.java).setAction(BubbleAccess.PAUSE),
                PendingIntent.FLAG_IMMUTABLE,
            )
        return NotificationCompat.Builder(this, BubbleAccess.CHANNEL)
            .setSmallIcon(R.drawable.notice)
            .setContentTitle(title)
            .setContentText(
                tr(
                    "Only while unlocked · Tap for settings",
                    "Solo al desbloquear · Toca para ajustes",
                ),
            )
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, tr("Pause reminders", "Pausar recordatorios"), pause)
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT < 30) return stopEarly(intent)
        return startReminders(intent)
    }

    // AGP 8.13.2 lint misses foregroundServiceType when src/debug/AndroidManifest.xml exists;
    // main manifest declares specialUse and verify-play.py checks the merged release bundle.
    @SuppressLint("ForegroundServiceType")
    private fun enterForeground() {
        if (Build.VERSION.SDK_INT >= 34)
            startForeground(752, controls(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(752, controls())
    }

    /**
     * Bubbles can be paused, switched off or lose access between asking Android for the service and
     * the service starting. A start made with startForegroundService must still call
     * startForeground before stopping, or Android stops the whole app.
     */
    private fun stopEarly(intent: Intent?): Int {
        if (intent?.getBooleanExtra(BubbleAccess.PROMISED, false) == true && !store.running.value)
            runCatching {
                enterForeground()
                stopForeground(STOP_FOREGROUND_REMOVE)
            }
        stopSelf()
        return START_NOT_STICKY
    }

    @RequiresApi(30)
    private fun startReminders(intent: Intent?): Int {
        if (intent?.action == BubbleAccess.PAUSE) {
            store.pauseAll()
            return stopEarly(intent)
        }
        if (!active()) return stopEarly(intent)
        if (!store.running.value) {
            try {
                enterForeground()
                ContextCompat.registerReceiver(
                    this,
                    screen,
                    IntentFilter(Intent.ACTION_SCREEN_OFF),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                listening = true
                store.running.value = true
                store.notice.value = null
                scope.launch { runClock() }
                scope.launch { keepDots() }
            } catch (_: RuntimeException) {
                store.notice.value = BubbleResult.UNAVAILABLE.message()
                stopSelf()
                return START_NOT_STICKY
            }
        }
        if (intent?.action == BubbleAccess.TEST) {
            if (test?.isActive == true) return START_NOT_STICKY
            val sample = store.firstActive ?: return START_NOT_STICKY
            store.notice.value = null
            test = scope.launch {
                try {
                    for (i in 8 downTo 1) {
                        if (!store.unchanged(sample) || !active()) return@launch
                        store.countdown.value = i
                        delay(1000)
                    }
                    if (!store.unchanged(sample)) return@launch
                    val result = display(sample)
                    if (store.unchanged(sample)) store.notice.value = result.message()
                } finally {
                    store.countdown.value = 0
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun active() =
        store.outside.value && store.firstActive != null && BubbleAccess.ready(this)

    @RequiresApi(30)
    private suspend fun display(entry: BubbleEntry): BubbleResult {
        if (!active()) return BubbleResult.UNAVAILABLE
        if (store.inBridge) return BubbleResult.SWITCH
        if (!canDisplayBubble()) return BubbleResult.LOCKED
        if (window != null) return BubbleResult.UNAVAILABLE
        return try {
            val surface = BubbleWindow(this)
            window = surface
            surface.show(entry.rule) {
                !store.inBridge && store.unchanged(entry) && canDisplayBubble() && active()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: RuntimeException) {
            BubbleResult.UNAVAILABLE
        } finally {
            window?.hide()
            window = null
        }
    }

    @RequiresApi(30)
    private suspend fun runClock() {
        while (currentCoroutineContext().isActive && active()) {
            val now = System.currentTimeMillis()
            if (store.inBridge) {
                // While Alarmoment is open its screen owns the clock and skips the occurrence.
                delay(1000)
                continue
            }
            if (store.waitIfEarly(now, 15000L)) continue
            val entry = store.tick(test?.isActive != true && canDisplayBubble(), now)
            if (entry != null) {
                val result = display(entry)
                if (result == BubbleResult.SHOWN) {
                    store.counted(entry.id)
                    // The persistent circle appears once the bubble has floated by.
                    if (entry.rule.persistent) store.pin(entry.id)
                }
                val latest = store.current(entry.id)
                if (result != BubbleResult.SHOWN && latest?.history?.shown == now)
                    store.record(entry.id, latest.history.copy(shown = entry.history.shown))
            }
            delay(500)
        }
        if (store.outside.value && store.firstActive != null) {
            store.notice.value = BubbleResult.UNAVAILABLE.message()
        }
        stopSelf()
    }

    /**
     * Persistent bubbles follow the same safety rules as the floating ones: hidden while locked, in
     * a call, while an alarm rings or while Alarmoment itself is open. Each circle also hides itself
     * for the keyboard and for full-screen apps.
     */
    @RequiresApi(30)
    private suspend fun keepDots() {
        val surface =
            dots ?: runCatching { BubbleDots(this, store) }.getOrNull()?.also { dots = it } ?: return
        try {
            while (currentCoroutineContext().isActive) {
                surface.sync(
                    store.reminders.value,
                    store.pinned.value,
                    store.shownToday.value.on(System.currentTimeMillis()),
                    allowed = !store.inBridge && canDisplayBubble(),
                )
                delay(400)
            }
        } finally {
            surface.close()
            dots = null
        }
    }

    override fun onDestroy() {
        // Remove the circles now; the loop's own cleanup only runs after the scope is cancelled.
        if (Build.VERSION.SDK_INT >= 30) dots?.close()
        dots = null
        scope.cancel()
        window?.hide()
        if (listening) unregisterReceiver(screen)
        store.running.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
